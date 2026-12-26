package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TripMeterTest {
    private val meter = TripMeter()
    private var second = 0L

    /** One fix per second, [north] metres from a fixed origin. */
    private fun fix(north: Double, speed: Float, accuracy: Float = 5f, seconds: Long = 1) {
        second += seconds
        meter.add(10.0 + north / METRES_PER_DEGREE, 76.0, speed, accuracy, second * 1_000_000_000)
    }

    @Test
    fun `steady drive measures its length and top speed`() {
        for (i in 0..100) fix(i * 20.0, 20f)
        assertEquals(2000.0, meter.distance, 1.0)
        assertEquals(20f, meter.maxSpeed)
    }

    @Test
    fun `an hour parked adds nothing`() {
        val random = Random(1)
        repeat(3600) { fix(random.nextDouble(-6.0, 6.0), 0f) }
        assertEquals(0.0, meter.distance, 0.0)
        assertEquals(1, meter.route.size)
    }

    @Test
    fun `a bad fix after a long stop adds nothing`() {
        repeat(600) { fix(0.0, 0f) }
        fix(2000.0, 0f, accuracy = 30f)
        repeat(60) { fix(0.0, 0f) }
        assertEquals(0.0, meter.distance, 0.0)
    }

    @Test
    fun `a bad first fix is abandoned, not driven to`() {
        fix(-3000.0, 10f)
        for (i in 0..105) fix(i * 10.0, 10f)
        assertEquals(1000.0, meter.distance, 1.0)
    }

    @Test
    fun `wild jumps and vague fixes are ignored`() {
        fix(0.0, 10f)
        fix(5000.0, 90f)
        fix(3.0, 90f, accuracy = 80f)
        fix(30.0, 10f)
        assertEquals(30.0, meter.distance, 0.1)
        assertEquals(10f, meter.maxSpeed)
    }

    @Test
    fun `a tunnel is bridged`() {
        fix(0.0, 20f)
        fix(1200.0, 20f, seconds = 60)
        assertEquals(1200.0, meter.distance, 1.0)
    }

    @Test
    fun `movement while paused is not counted`() {
        fix(0.0, 10f)
        fix(10.0, 10f)
        meter.pause()
        fix(900.0, 10f, seconds = 90)
        fix(910.0, 10f)
        assertEquals(20.0, meter.distance, 0.1)
    }

    @Test
    fun `route ends where the trip ended`() {
        for (i in 0..7) fix(i * 1.5, 1.5f)
        meter.pause()
        val route = meter.route
        assertEquals(mercatorY(10.0 + 10.5 / METRES_PER_DEGREE).toDouble(), route.y(route.size - 1).toDouble(), 1.0)
    }

    private companion object {
        const val METRES_PER_DEGREE = 111_195.08
    }
}

class RouteTest {
    @Test
    fun `survives a round trip through bytes`() {
        val route = Route()
        for (i in 0 until 1000) route.add(i, -i)
        val copy = Route.fromBytes(route.toBytes())
        assertEquals(1000, copy.size)
        assertEquals(999, copy.x(999))
        assertEquals(-999, copy.y(999))
    }

    @Test
    fun `stays bounded and ordered however long the trip`() {
        val route = Route()
        for (i in 0 until 200_000) route.add(i, i)
        assertTrue(route.size <= Route.MAX_POINTS)
        assertEquals(0, route.x(0))
        assertEquals(199_999, route.x(route.size - 1))
        for (i in 1 until route.size) assertTrue(route.x(i) > route.x(i - 1))
        assertTrue(route.spacing > 5.0)
    }
}

class UnitsTest {
    @Test
    fun `typed values survive conversion to metric and back`() {
        for (unit in SpeedUnit.entries) {
            for (n in 1..500) assertEquals("$n", speedText((n / unit.perMs).toDouble(), unit))
            for (n in 0..999_999) assertEquals(n, unit.wholeDistance(unit.toMetres(n)))
        }
    }

    @Test
    fun `mercator covers the world`() {
        assertEquals(0, mercatorX(-180.0))
        assertEquals(WORLD / 2, mercatorX(0.0))
        assertEquals(WORLD / 2, mercatorY(0.0))
        assertTrue(mercatorY(85.0) < mercatorY(-85.0))
    }

    @Test
    fun `average speed matches distance over time`() {
        assertEquals(17.7, averageSpeed(320.0, 65_000) * SpeedUnit.KMH.perMs, 0.05)
        assertEquals(0.0, averageSpeed(0.0, 0), 0.0)
    }

    @Test
    fun `duration is hours minutes seconds`() {
        assertEquals("00:41:48", formatDuration(2_508_999))
        assertEquals("123:00:01", formatDuration(442_801_000))
    }
}
