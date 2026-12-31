package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTelemetryTest {

    @Test
    fun routeTelemetryRoundTripAndLowDataConversion() {
        val route = Route(withTelemetry = true)
        route.add(x = 1000, y = 2000, speed = 12.5f, elapsedMs = 0L, longG = 0.0f, latG = 0.0f, distanceM = 0.0)
        route.add(x = 1100, y = 2100, speed = 22.3f, elapsedMs = 4500L, longG = 0.34f, latG = -0.18f, distanceM = 84.5)
        route.add(x = 1200, y = 2200, speed = 5.0f, elapsedMs = 9000L, longG = -0.52f, latG = 0.05f, distanceM = 140.2)

        val decoded = Route.fromBytes(route.toBytes())
        assertTrue(decoded.hasTelemetry)
        assertEquals(3, decoded.size)
        assertEquals(1100, decoded.x(1))
        assertEquals(2100, decoded.y(1))
        assertEquals(22.3f, decoded.speed(1), 0.02f)
        assertEquals(4500L, decoded.elapsedMs(1))
        assertEquals(0.34f, decoded.longG(1), 0.002f)
        assertEquals(-0.18f, decoded.latG(1), 0.002f)
        assertEquals(84.5, decoded.distanceM(1), 0.01)

        val lowBytes = route.toLowDataBytes()
        assertEquals(8 * 3, lowBytes.size)
        val low = Route.fromBytes(lowBytes)
        assertFalse(low.hasTelemetry)
        assertEquals(3, low.size)
        assertEquals(1200, low.x(2))
        assertEquals(2200, low.y(2))
    }

    @Test
    fun pocketModeSmoothsHarderThanRigidMount() {
        val mount = SensorFusionFilter(MountMode.MOUNT)
        val pocket = SensorFusionFilter(MountMode.POCKET)

        // Start steady at 0
        mount.update(0f, null, null, null)
        pocket.update(0f, null, null, null)

        // Single sharp spike (e.g. bump or pocket shake)
        mount.update(-0.6f, null, null, null)
        pocket.update(-0.6f, null, null, null)

        assertTrue("Rigid mount should respond faster than pocket mode", -mount.longG > -pocket.longG)
    }

    @Test
    fun tripMeterTracksAccelerationBrakingAndLongestBrakeDistance() {
        val meter = TripMeter(MountMode.MOUNT)
        val baseLat = 12.9716
        val baseLon = 77.5946
        var t = 1_000_000_000L

        // Start moving at 10 m/s
        meter.add(baseLat, baseLon, speed = 10f, accuracy = 5f, nanos = t)

        // Strong acceleration to 22 m/s over 2s
        t += 1_000_000_000L
        meter.add(baseLat + 0.00014, baseLon, speed = 16f, accuracy = 5f, nanos = t)
        t += 1_000_000_000L
        meter.add(baseLat + 0.00032, baseLon, speed = 22f, accuracy = 5f, nanos = t)

        // Hard braking down to 4 m/s over 3s
        t += 1_000_000_000L
        meter.add(baseLat + 0.00048, baseLon, speed = 15f, accuracy = 5f, nanos = t)
        t += 1_000_000_000L
        meter.add(baseLat + 0.00059, baseLon, speed = 9f, accuracy = 5f, nanos = t)
        t += 1_000_000_000L
        meter.add(baseLat + 0.00066, baseLon, speed = 4f, accuracy = 5f, nanos = t)

        assertTrue("Should detect acceleration time", meter.accelMs > 0)
        assertTrue("Should detect braking time", meter.brakeMs > 0)
        assertTrue("Should count at least one braking event", meter.brakeCount >= 1)
        assertTrue("Should record positive longest brake distance", meter.longestBrakeDist > 0.0)
        assertTrue("Should record max accel G", meter.maxAccelG > 0.1f)
        assertTrue("Should record max brake G", meter.maxBrakeG > 0.1f)
        assertTrue("Route should contain telemetry samples", meter.route.hasTelemetry)
        assertTrue("Route should record points", meter.route.size >= 2)
    }
}
