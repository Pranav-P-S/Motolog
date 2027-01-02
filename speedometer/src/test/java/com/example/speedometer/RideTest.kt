package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

class AutoPauseTest {
    private val auto = AutoPause()

    @Test
    fun `stops from when the standing began and restarts on moving`() {
        assertNull(auto.onFix(10f, 0))
        for (t in 1000L..5000L step 1000) assertNull(auto.onFix(0f, t))
        assertEquals(1000L, auto.onFix(0.2f, 6000))
        assertTrue(auto.paused)
        for (t in 7000L..60_000L step 1000) assertNull(auto.onFix(0f, t))
        assertNull(auto.onFix(0.7f, 61_000)) // wandering
        assertEquals(60_000L, auto.onFix(3f, 62_000))
        assertFalse(auto.paused)
    }

    @Test
    fun `a short stop is not a pause`() {
        for (i in 0L..50L) assertNull(auto.onFix(if (i % 5 == 0L) 4f else 0f, i * 1000))
    }

    @Test
    fun `creeping is neither standing nor moving on`() {
        auto.onFix(0f, 0)
        assertNull(auto.onFix(0.6f, 3000)) // moved a little, so the count starts again
        for (t in 4L..8L) assertNull(auto.onFix(0f, t * 1000))
        assertEquals(4000L, auto.onFix(0f, 9000))
        for (t in 10L..20L) assertNull(auto.onFix(0.9f, t * 1000))
        assertEquals(9000L, auto.onFix(1f, 21_000)) // the creeping was movement after all
    }

    @Test
    fun `after signal loss the pause ends where standing was last seen`() {
        for (t in 0L..5L) auto.onFix(0f, t * 1000)
        assertTrue(auto.paused)
        assertEquals(5000L, auto.onFix(15f, 300_000))
    }

    @Test
    fun `a gap between two standstills is not standing`() {
        auto.onFix(0f, 0)
        assertNull(auto.onFix(0f, 120_000))
        assertEquals(120_000L, (121L..125L).firstNotNullOf { auto.onFix(0f, it * 1000) })
    }
}

class ClimbTest {
    @Test
    fun `wandering on the flat is not climbing`() {
        val climb = Climb()
        assertNull(climb.total)
        val random = Random(1)
        repeat(3600) { climb.add(100 + random.nextDouble(-6.0, 6.0)) }
        assertEquals(0f, climb.total)
    }

    @Test
    fun `hills add up`() {
        val climb = Climb()
        repeat(3) {
            for (i in 0..200) climb.add(i * 0.5)
            for (i in 200 downTo 0) climb.add(i * 0.5)
        }
        assertEquals(300f, climb.total!!, 30f) // a little low: the last metres to each top are within the noise
    }

    @Test
    fun `a break does not count`() {
        val climb = Climb()
        repeat(60) { climb.add(0.0) }
        climb.restart()
        repeat(60) { climb.add(500.0) }
        assertEquals(0f, climb.total)
    }
}

class SeaLevelTest {
    @Test
    fun `is read from a position sentence only`() {
        assertEquals(-94.5, seaLevelIn("\$GNGGA,092750.000,0955.87,N,07616.03,E,1,8,1.03,11.7,M,-94.5,M,,*76\r\n")!!, 0.0)
        assertNull(seaLevelIn("\$GPGGA,092750.000,,,,,0,0,,,M,,M,,*66"))
        assertNull(seaLevelIn("\$GPGGA,092750.000,0955.87,N,07616.03,E,1,8,1.03,11.7,M,0.0,M,,*76"))
        assertNull(seaLevelIn("\$GPRMC,092750.000,A,5321.6802,N,00630.3372,W,0.02,31.66,280511,,,A*43"))
        assertNull(seaLevelIn(""))
    }
}

class TripTotalsTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) =
        Calendar.getInstance(zone, Locale.UK).apply { clear(); set(year, month - 1, day, hour, 0) }

    private fun trip(at: Calendar, metres: Double) = Trip(at.timeInMillis, 1000, metres, 1f, Vehicle.CAR)

    @Test
    fun `each trip counts in its week, month and year`() {
        // Wednesday 2 April 2025: the week began on Monday 31 March, in the month before.
        val now = at(2025, 4, 2)
        val trips = listOf(
            trip(at(2025, 4, 2, 8), 1.0), trip(at(2025, 4, 1, 0), 10.0), trip(at(2025, 3, 31, 0), 100.0),
            trip(at(2025, 3, 30, 23), 1000.0), trip(at(2024, 12, 31, 23), 10_000.0)
        )
        val (week, month, year) = TripTotals.of(trips, now)
        assertEquals(111.0, week.metres, 0.0)
        assertEquals(3, week.count)
        assertEquals(11.0, month.metres, 0.0)
        assertEquals(1111.0, year.metres, 0.0)
    }

    @Test
    fun `a week can begin on Sunday`() {
        val now = at(2025, 4, 6).apply { firstDayOfWeek = Calendar.SUNDAY }
        assertEquals(0, TripTotals.of(listOf(trip(at(2025, 4, 5), 1.0)), now)[0].count)
    }
}

class HeadingTest {
    @Test
    fun `names the nearest of eight points`() {
        assertEquals("N 0°", formatHeading(0f))
        assertEquals("N 22°", formatHeading(22.4f))
        assertEquals("NE 23°", formatHeading(23f))
        assertEquals("S 180°", formatHeading(180f))
        assertEquals("N 340°", formatHeading(340f))
        assertEquals("N 0°", formatHeading(359.7f))
    }

    @Test
    fun `heights follow the unit`() {
        assertEquals("100 m", formatHeight(100.0, SpeedUnit.KMH))
        assertEquals("328 ft", formatHeight(100.0, SpeedUnit.MPH))
        assertEquals("-3 m", formatHeight(-3.0, SpeedUnit.KMH))
    }
}
