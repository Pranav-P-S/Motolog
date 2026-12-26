package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugeScaleTest {
    @Test
    fun `common dials get round, even labels`() {
        assertEquals(listOf(0, 40, 80, 120, 160, 200, 240), GaugeScale(240).labels)
        assertEquals(listOf(0, 20, 40, 60, 80, 100), GaugeScale(100).labels)
        assertEquals(listOf(0, 10, 20, 30, 40, 50, 60), GaugeScale(60).labels)
    }

    @Test
    fun `an awkward maximum is still shown, without crowding`() {
        assertEquals(listOf(0, 20, 40, 60, 80, 100, 130), GaugeScale(130).labels)
        assertEquals(listOf(0, 20, 40, 60, 80, 100, 127), GaugeScale(127).labels)
    }

    @Test
    fun `every allowed maximum gives a readable dial that ends on it`() {
        for (max in GaugeScale.RANGE) {
            val scale = GaugeScale(max)
            assertEquals(max, scale.labels.last())
            assertTrue("$max has ${scale.labels.size} labels", scale.labels.size in 4..9)
            for ((a, b) in scale.labels.zipWithNext()) assertTrue("$max: $a, $b", b - a >= 0.6 * scale.step)
        }
    }
}
