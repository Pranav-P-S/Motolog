package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class GlideTest {
    private fun Glide.run(ms: Long, frame: Long = 16): List<Float> = List((ms / frame).toInt()) { step(frame.toFloat()); value }

    @Test
    fun `arrives without overshooting, then rests`() {
        val glide = Glide(rate = 5f, tolerance = 0.05f).apply { target = 100f }
        val path = glide.run(1000)
        assertEquals(path.sorted(), path)
        assertTrue("${path.last()}", path.last() in 94f..100f)
        glide.run(2000)
        assertEquals(100f, glide.value, 0f)
        assertTrue(glide.resting)
    }

    @Test
    fun `is still moving when the next fix comes, and never jolts`() {
        val glide = Glide(rate = 5f, tolerance = 0.05f)
        val steps = ArrayList<Float>()
        for (fix in 1..8) { // speeding up by 10 every second
            glide.target = fix * 10f
            val path = listOf(glide.value) + glide.run(1000)
            path.zipWithNext { a, b -> steps += b - a }
        }
        val settled = steps.drop(125) // after the first two seconds
        assertTrue(settled.all { it > 0 })
        // From one frame to the next the movement changes by a small part of its usual size
        assertTrue(settled.zipWithNext { a, b -> abs(b - a) }.max() < 0.1f)
    }

    @Test
    fun `never leaves the range of the measured speeds, whatever they do`() {
        val random = Random(3)
        val glide = Glide(rate = 6f, tolerance = 0.05f)
        repeat(2000) {
            val last = glide.target
            glide.target = if (random.nextInt(4) == 0) last + random.nextFloat() else random.nextFloat() * 200
            val range = minOf(last, glide.target, glide.value)..maxOf(last, glide.target, glide.value)
            // Fixes can also come early or late
            for (at in glide.run(random.nextLong(100, 1500), random.nextLong(4, 40))) assertTrue("$at, $range", at in range)
        }
    }

    @Test
    fun `is close within a second and comes to rest in two`() {
        val glide = Glide(rate = 6f, tolerance = 0.05f).apply { target = 60f }
        glide.run(1000)
        assertEquals(60f, glide.value, 1.5f)
        glide.target = 0f
        glide.run(1000)
        assertEquals(0f, glide.value, 1.5f)
        glide.run(1000)
        assertTrue(glide.resting)
    }

    @Test
    fun `turns take the shorter way`() {
        assertEquals(20f, turn(350f, 10f), 0f)
        assertEquals(-20f, turn(10f, 350f), 0f)
        assertEquals(90f, turn(0f, 90f), 0f)
        assertEquals(0f, turn(359f, 359f), 0f)
        assertEquals(-10f, turn(370f, 0f), 0f) // after passing north on the way
    }

    @Test
    fun `slow and fast screens end up in the same place`() {
        val slow = Glide(5f, 0.05f).apply { target = 50f }
        val fast = Glide(5f, 0.05f).apply { target = 50f }
        slow.run(480, 48)
        fast.run(480, 8)
        assertEquals(fast.value, slow.value, 0.01f)
    }
}
