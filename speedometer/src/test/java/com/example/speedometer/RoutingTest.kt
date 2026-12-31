package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {

    @Test
    fun decodePolyline6EmptyReturnsEmpty() {
        assertTrue(decodePolyline6("").isEmpty())
    }

    @Test
    fun decodePolyline6RoundTripsCoordinates() {
        val input = listOf(
            GeoPoint(38.5, -120.2),
            GeoPoint(40.7, -120.95),
            GeoPoint(43.252, -126.453)
        )
        val encoded = encodePolyline6(input)
        val decoded = decodePolyline6(encoded)
        assertEquals(input.size, decoded.size)
        for (i in input.indices) {
            assertEquals(input[i].lat, decoded[i].lat, 1e-6)
            assertEquals(input[i].lon, decoded[i].lon, 1e-6)
        }
    }

    @Test
    fun profileMatchesVehicleType() {
        assertEquals("cycling", Routing.profileFor(Vehicle.BICYCLE))
        assertEquals("driving", Routing.profileFor(Vehicle.CAR))
        assertEquals("driving", Routing.profileFor(Vehicle.MOTORBIKE))
    }

    private fun encodePolyline6(points: List<GeoPoint>): String {
        val out = StringBuilder()
        var lastLat = 0
        var lastLon = 0
        for (p in points) {
            val lat = Math.round(p.lat * 1e6).toInt()
            val lon = Math.round(p.lon * 1e6).toInt()
            encodeDelta(lat - lastLat, out)
            encodeDelta(lon - lastLon, out)
            lastLat = lat
            lastLon = lon
        }
        return out.toString()
    }

    private fun encodeDelta(delta: Int, out: StringBuilder) {
        var v = if (delta < 0) (delta shl 1).inv() else (delta shl 1)
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f)) + 63).toChar())
            v = v shr 5
        }
        out.append((v + 63).toChar())
    }
}
