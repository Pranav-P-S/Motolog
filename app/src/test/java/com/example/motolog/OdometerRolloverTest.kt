package com.example.motolog

import com.example.motolog.domain.fuel.OdometerRolloverHandler
import org.junit.Assert.assertEquals
import org.junit.Test

class OdometerRolloverTest {

    @Test
    fun testStandardOdometerIncrement() {
        val delta = OdometerRolloverHandler.calculateDelta(currentOdo = 50250.0, previousOdo = 50000.0)
        assertEquals(250.0, delta, 0.001)
    }

    @Test
    fun testFiveDigitAnalogRollover() {
        // Motorcycle analog odometer reaches 99,950 km and rolls over to 00,120 km
        val delta = OdometerRolloverHandler.calculateDelta(currentOdo = 120.0, previousOdo = 99950.0)
        // Expected delta: (100,000 - 99,950) + 120 = 50 + 120 = 170 km
        assertEquals(170.0, delta, 0.001)
    }

    @Test
    fun testInstrumentClusterReplacementNegativeDelta() {
        // Motorcycle instrument cluster was replaced with a new gauge cluster (45,000 km -> 150 km)
        // Must handle negative delta safely without arithmetic overflow or application crash
        val delta = OdometerRolloverHandler.calculateDelta(currentOdo = 150.0, previousOdo = 45000.0)
        assertEquals(0.0, delta, 0.001)
    }

    @Test
    fun testTripOverrideTakesPrecedence() {
        // When trip meter is provided, it takes precedence regardless of cluster swaps
        val delta = OdometerRolloverHandler.calculateDelta(currentOdo = 150.0, previousOdo = 45000.0, tripOverride = 220.0)
        assertEquals(220.0, delta, 0.001)
    }
}
