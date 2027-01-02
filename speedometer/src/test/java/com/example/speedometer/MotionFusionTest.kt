package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A simulated vehicle with a phone fixed at any angle, sensors with realistic noise and bias, and a GPS that
 * reports once a second. Real rides will be rougher; this proves the geometry, not the accuracy on the road.
 */
private class Ride(seed: Long, private val phone: FloatArray, private val frameYaw: Double = 1.1) {
    private val random = Random(seed)
    val fusion = MotionFusion()
    var speed = 0.0
    var course = 0.4
    var east = 0.0
    var north = 0.0
    var travelled = 0.0
    private var nanos = 1_000_000_000L
    private var sinceFix = 0.0
    private var driftYaw = frameYaw
    var longitudinalError = ArrayList<Double>()

    /** Drives with a given push (m/s²) and clockwise turn (rad/s). */
    fun drive(seconds: Double, push: Double = 0.0, turn: Double = 0.0, gps: Boolean = true) {
        repeat((seconds / DT).toInt()) {
            val from = speed
            speed = (speed + push * DT).coerceAtLeast(0.0)
            val along = (speed - from) / DT
            val rate = if (speed > 0) turn else 0.0
            course += rate * DT
            east += speed * sin(course) * DT
            north += speed * cos(course) * DT
            travelled += speed * DT
            nanos += (DT * 1e9).toLong()
            sense(along, rate)
            sinceFix += DT
            if (gps && sinceFix >= 1.0) {
                sinceFix = 0.0
                val noisy = (speed + 0.1 * random.nextGaussian()).coerceAtLeast(0.0)
                val heading = if (noisy >= MIN_SPEED) course + 0.02 * random.nextGaussian() else null
                val accel = fusion.onFix(MotionFix(nanos, noisy.toFloat(), heading))
                val middle = accel?.course
                if (middle != null) longitudinalError += accel.east * sin(middle) + accel.north * cos(middle) - along
            }
        }
    }

    private fun sense(along: Double, rate: Double) {
        val shake = if (speed > 0) 0.8 else 0.15
        val right = speed * rate
        // East-north-up truth, then the gyroscope's own frame, whose yaw is arbitrary and slowly drifts.
        val e = along * sin(course) + right * cos(course)
        val n = along * cos(course) - right * sin(course)
        driftYaw += 0.0003 * DT
        val x = e * cos(driftYaw) + n * sin(driftYaw)
        val y = -e * sin(driftYaw) + n * cos(driftYaw)
        val accel = toPhone(
            x + 0.05 + shake * random.nextGaussian(), y - 0.04 + shake * random.nextGaussian(), shake * random.nextGaussian()
        )
        val gyro = toPhone(0.02 * random.nextGaussian(), 0.02 * random.nextGaussian(), -rate + 0.001 + 0.02 * random.nextGaussian())
        val level = FloatArray(3)
        rotate(phone, gyro[0], gyro[1], gyro[2], level)
        fusion.onTurn(level[2])
        rotate(phone, accel[0], accel[1], accel[2], level)
        fusion.onAccel(nanos, level[0], level[1], level[2], hasFix = sinceFix < 2)
    }

    /** What a phone held at this attitude would feel: the transpose undoes the rotation. */
    private fun toPhone(x: Double, y: Double, z: Double) = FloatArray(3) {
        (phone[it] * x + phone[3 + it] * y + phone[6 + it] * z).toFloat()
    }

    /** A few minutes of junctions and bends, as in any town. */
    fun town() = repeat(4) {
        drive(6.0, push = 2.0)
        drive(8.0)
        drive(4.0, turn = 0.3)
        drive(10.0)
        drive(4.0, turn = -0.35)
        drive(5.0, push = -2.4)
        drive(6.0)
    }

    private companion object {
        const val DT = 0.02
    }
}

/** Row-major rotation from three angles: any way a phone can lie. */
private fun attitude(a: Double, b: Double, c: Double): FloatArray {
    val (ca, sa) = cos(a) to sin(a)
    val (cb, sb) = cos(b) to sin(b)
    val (cc, sc) = cos(c) to sin(c)
    return doubleArrayOf(
        ca * cb, ca * sb * sc - sa * cc, ca * sb * cc + sa * sc,
        sa * cb, sa * sb * sc + ca * cc, sa * sb * cc - ca * sc,
        -sb, cb * sc, cb * cc
    ).map { it.toFloat() }.toFloatArray()
}

class MotionFusionTest {
    private val attitudes = Random(5).let { r -> List(12) { attitude(r.nextDouble() * 6, r.nextDouble() * 6, r.nextDouble() * 6) } }

    @Test
    fun `finds the direction of travel however the phone lies`() {
        for ((i, phone) in attitudes.withIndex()) {
            val yaw = i * 0.5 - 3
            val ride = Ride(i.toLong(), phone, yaw)
            ride.town()
            assertTrue("attitude $i", ride.fusion.aligner.aligned)
            // The simulated frame is turned by yaw from east-north, and drifts a little during the ride.
            val error = abs(wrapAngle(ride.fusion.aligner.offset - yaw))
            assertTrue("attitude $i is off by ${Math.toDegrees(error)}°", error < Math.toRadians(8.0))
            val late = ride.longitudinalError.takeLast(60)
            assertTrue("acceleration is off by ${late.sumOf(::abs) / late.size}", late.sumOf(::abs) / late.size < 0.25)
        }
    }

    @Test
    fun `claims nothing before the vehicle has accelerated or turned`() {
        val ride = Ride(1, attitudes[0])
        ride.speed = 15.0
        ride.drive(120.0)
        assertFalse(ride.fusion.aligner.aligned)
        assertEquals(0.0, ride.fusion.reckoner.distance, 0.0)
    }

    @Test
    fun `carries on through a tunnel`() {
        val errors = attitudes.mapIndexed { i, phone ->
            val ride = Ride(100L + i, phone)
            ride.fusion.reckoner.limit = 180.0
            ride.town()
            ride.drive(8.0, push = 2.0)
            ride.drive(3.0)
            val east = ride.east
            val north = ride.north
            val before = ride.travelled
            ride.drive(20.0, gps = false)
            ride.drive(8.0, turn = 0.1, gps = false)
            ride.drive(4.0, push = -1.5, gps = false)
            ride.drive(28.0, gps = false)
            val r = ride.fusion.reckoner
            val length = ride.travelled - before
            assertEquals(60.0, r.seconds, 1.5)
            assertEquals("distance, attitude $i", length, r.distance, 0.2 * length)
            (hypot(r.east - (ride.east - east), r.north - (ride.north - north)) / length)
                .also { println("tunnel %d: %.0f m of %.0f m, end off by %.0f %%".format(i, r.distance, length, it * 100)) }
        }
        assertTrue("average miss ${errors.average()}", errors.average() < 0.15)
    }

    @Test
    fun `stands still in an underground car park`() {
        val ride = Ride(9, attitudes[3])
        ride.fusion.reckoner.limit = 180.0
        ride.town()
        ride.drive(5.0, push = 2.0)
        ride.drive(10.0)
        ride.drive(10.0, gps = false)
        ride.drive(6.0, push = -2.0, gps = false)
        ride.drive(5.0, gps = false)
        assertEquals(0.0, ride.fusion.reckoner.speed, 0.0)
        val parked = ride.fusion.reckoner.distance
        ride.drive(60.0, gps = false)
        assertEquals(parked, ride.fusion.reckoner.distance, 1.0)
    }

    @Test
    fun `stops guessing at its time limit`() {
        val ride = Ride(2, attitudes[1])
        ride.town()
        ride.drive(6.0, push = 2.0)
        ride.drive(200.0, gps = false)
        assertTrue(ride.fusion.reckoner.expired)
        assertEquals(60.0, ride.fusion.reckoner.seconds, 0.1)
    }
}

class GapTest {
    private val start = 5_000_000_000L
    private val fixLat = 12.9716
    private val fixLon = 77.5946

    private fun bend(scale: Double = 1.0) = Gap(start, (1..20).map {
        val a = it / 20.0 * PI / 2
        GapPoint(200 * scale * (1 - cos(a)), 200 * scale * sin(a), it * 1000L, 15f)
    })

    @Test
    fun `an estimate is corrected to end at the next fix`() {
        val fitted = bend(1.1).fitTo(200.0, 200.0)!!
        assertEquals(200.0, fitted.points.last().east, 1e-6)
        assertEquals(200.0, fitted.points.last().north, 1e-6)
        assertEquals(314.0, fitted.length, 12.0)
    }

    @Test
    fun `a wild estimate is thrown away`() {
        assertNotNull(bend().fitTo(190.0, 215.0))
        assertNull(bend().fitTo(-200.0, 200.0))
    }

    @Test
    fun `a trip follows the bend instead of cutting across`() {
        val meter = TripMeter()
        meter.add(fixLat, fixLon, 15f, 5f, start)
        val end = offset(fixLat, fixLon, 200.0, 200.0)
        meter.add(end.lat, end.lon, 15f, 5f, start + 20_000_000_000, gap = bend(1.1))
        assertEquals(314.0, meter.distance, 12.0)
        assertEquals(15f, meter.maxSpeed, 0f)
        val straight = TripMeter()
        straight.add(fixLat, fixLon, 15f, 5f, start)
        straight.add(end.lat, end.lon, 15f, 5f, start + 20_000_000_000)
        assertEquals(283.0, straight.distance, 1.0)
        for (i in 1 until meter.route.size) {
            assertTrue(meter.route.distanceM(i) >= meter.route.distanceM(i - 1))
            assertTrue(meter.route.elapsedMs(i) >= meter.route.elapsedMs(i - 1))
        }
    }

    @Test
    fun `an estimate from another fix is ignored`() {
        val meter = TripMeter()
        meter.add(fixLat, fixLon, 15f, 5f, start + 1)
        val end = offset(fixLat, fixLon, 200.0, 200.0)
        meter.add(end.lat, end.lon, 15f, 5f, start + 20_000_000_000, gap = bend())
        assertEquals(283.0, meter.distance, 1.0)
    }

    @Test
    fun `a ride that ends out of sight keeps its estimate`() {
        val meter = TripMeter()
        meter.add(fixLat, fixLon, 15f, 5f, start)
        meter.pause(bend())
        assertEquals(314.0, meter.distance, 2.0)
        assertEquals(0f, meter.maxSpeed - 15f, 0f)
    }
}
