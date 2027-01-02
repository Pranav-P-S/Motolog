package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.DocumentType
import com.example.motolog.data.model.UrgencyStatus
import com.example.motolog.domain.dates.EpochDays
import com.example.motolog.domain.documents.DocumentExpiry
import com.example.motolog.domain.documents.ReminderStage
import com.example.motolog.domain.fuel.Trend
import com.example.motolog.domain.tco.CostHistory
import com.example.motolog.domain.tco.CostInterval
import com.example.motolog.domain.tco.VehicleComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

private val INDIA = TimeZone.getTimeZone("Asia/Kolkata")
private val NEW_YORK = TimeZone.getTimeZone("America/New_York")

private fun moment(zone: TimeZone, year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0) =
    GregorianCalendar(zone).apply { clear(); set(year, month - 1, day, hour, minute) }

private fun fuel(at: Calendar, price: Double, vehicleId: Long = 1, trip: Double = 0.0, economy: Double = 0.0) = FuelEntryEntity(
    vehicleId = vehicleId, timestamp = at.timeInMillis, odometerKm = 1000.0, tripDistanceKm = trip,
    fuelVolumeLiters = 10.0, totalPricePaid = price, pricePerLiter = price / 10, fuelEconomyKmL = economy
)

private fun expense(at: Calendar, amount: Double, vehicleId: Long = 1) =
    TcoExpenseEntity(vehicleId = vehicleId, timestamp = at.timeInMillis, category = "Tolls", amount = amount)

class DocumentReminderTest {
    @Test
    fun `each reminder begins on its day`() {
        val stages = mapOf(
            400L to ReminderStage.NONE, 31L to ReminderStage.NONE, 30L to ReminderStage.MONTH, 8L to ReminderStage.MONTH,
            7L to ReminderStage.WEEK, 2L to ReminderStage.WEEK, 1L to ReminderStage.TOMORROW, 0L to ReminderStage.TOMORROW,
            -1L to ReminderStage.EXPIRED, -900L to ReminderStage.EXPIRED
        )
        for ((daysLeft, stage) in stages) assertEquals("$daysLeft days", stage, ReminderStage.of(daysLeft))
    }

    @Test
    fun `reminders are shown once each, even when days are skipped`() {
        fun shown(days: List<Long>): List<ReminderStage> {
            var level = 0
            return days.map(ReminderStage::of).filter { stage -> (stage.level > level).also { if (it) level = stage.level } }
        }
        assertEquals(
            listOf(ReminderStage.MONTH, ReminderStage.WEEK, ReminderStage.TOMORROW, ReminderStage.EXPIRED),
            shown((40L downTo -5L).flatMap { listOf(it, it) })
        )
        assertEquals(listOf(ReminderStage.WEEK, ReminderStage.EXPIRED), shown(listOf(35, 5, -3)))
    }

    @Test
    fun `a document is valid through its last day`() {
        assertEquals(UrgencyStatus.NEAR_SERVICE, DocumentExpiry.urgency(0))
        assertEquals(UrgencyStatus.OVERDUE, DocumentExpiry.urgency(-1))
        assertEquals(UrgencyStatus.HEALTHY, DocumentExpiry.urgency(31))
    }

    @Test
    fun `an unknown type from a backup is kept as other`() {
        assertEquals(DocumentType.EMISSIONS, DocumentType.fromString("EMISSIONS"))
        assertEquals(DocumentType.OTHER, DocumentType.fromString("something new"))
    }
}

class EpochDaysTest {
    @Test
    fun `the day is the one on the phone's calendar`() {
        val day = EpochDays.of(moment(INDIA, 2027, 1, 2, 0, 5).timeInMillis, INDIA) // still 1 January in UTC
        assertEquals("2027-01-02", EpochDays.format(day, "yyyy-MM-dd"))
        assertEquals(day, EpochDays.of(moment(NEW_YORK, 2027, 1, 2, 23, 55).timeInMillis, NEW_YORK)) // 3 January in UTC
        assertEquals(-1L, EpochDays.of(-1, TimeZone.getTimeZone("UTC")))
    }

    @Test
    fun `picker dates survive the round trip`() {
        for (day in longArrayOf(-400, 0, 20_455, 40_000)) assertEquals(day, EpochDays.fromUtcMillis(EpochDays.toUtcMillis(day)))
    }

    @Test
    fun `moving an expense keeps its time of day`() {
        val now = moment(INDIA, 2027, 1, 2, 23, 40).timeInMillis
        val day = EpochDays.of(moment(INDIA, 2024, 2, 29).timeInMillis, INDIA)
        val moved = EpochDays.withDay(now, day, INDIA)
        assertEquals(moment(INDIA, 2024, 2, 29, 23, 40).timeInMillis, moved)
        assertEquals(day, EpochDays.of(moved, INDIA))
    }

    @Test
    fun `an hour skipped for summer time stays on its date`() {
        val day = EpochDays.of(moment(NEW_YORK, 2026, 3, 8).timeInMillis, NEW_YORK) // 2:00 to 3:00 does not exist
        assertEquals(day, EpochDays.of(EpochDays.withDay(moment(NEW_YORK, 2026, 7, 1, 2, 30).timeInMillis, day, NEW_YORK), NEW_YORK))
    }
}

class CostHistoryTest {
    private val now = moment(INDIA, 2027, 1, 31, 18)

    @Test
    fun `months begin and end at local midnight`() {
        val periods = CostHistory.of(
            listOf(fuel(moment(INDIA, 2026, 11, 30, 23, 59), 100.0), fuel(moment(INDIA, 2026, 12, 1, 0, 0), 40.0)),
            listOf(expense(moment(INDIA, 2026, 12, 31, 23, 59), 5.0), expense(moment(INDIA, 2027, 1, 1, 0, 0), 7.0)),
            CostInterval.MONTH, now
        )
        assertEquals(listOf(100.0 to 0.0, 40.0 to 5.0, 0.0 to 7.0), periods.map { it.fuel to it.other })
        assertEquals(moment(INDIA, 2026, 11, 1, 0).timeInMillis, periods.first().start)
        assertEquals(45.0, periods[1].total, 0.0)
    }

    @Test
    fun `years add up, and quiet ones between stay visible`() {
        val periods = CostHistory.of(
            listOf(fuel(moment(INDIA, 2024, 2, 29), 10.0), fuel(moment(INDIA, 2024, 12, 31, 23, 59), 20.0)),
            listOf(expense(moment(INDIA, 2026, 6, 1), 3.0)), CostInterval.YEAR, now
        )
        assertEquals(listOf(30.0, 0.0, 3.0, 0.0), periods.map { it.total }) // 2024 to 2027
    }

    @Test
    fun `only the last 12 months and 6 years are shown`() {
        val old = listOf(fuel(moment(INDIA, 2015, 1, 1), 10.0))
        assertTrue(CostHistory.of(old, emptyList(), CostInterval.MONTH, now).isEmpty())
        assertTrue(CostHistory.of(old, emptyList(), CostInterval.YEAR, now).isEmpty())
        val monthly = (0..30).map { fuel((now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 15); add(Calendar.MONTH, -it) }, 1.0) }
        assertEquals(List(12) { 1.0 }, CostHistory.of(monthly, emptyList(), CostInterval.MONTH, now).map { it.total })
        assertEquals(4, CostHistory.of(monthly, emptyList(), CostInterval.YEAR, now).size)
    }

    @Test
    fun `the given moment is left unchanged`() {
        val before = now.timeInMillis
        CostHistory.of(emptyList(), emptyList(), CostInterval.YEAR, now)
        assertEquals(before, now.timeInMillis)
    }
}

class VehicleComparisonTest {
    private fun vehicle(id: Long) = VehicleEntity(
        id = id, make = "Make", model = "$id", year = 2020, tankCapacityLiters = 12.0, usableReserveVolumeLiters = 2.0
    )

    @Test
    fun `every vehicle gets its own figures`() {
        val day = moment(INDIA, 2026, 5, 5)
        val figures = VehicleComparison.of(
            listOf(vehicle(2), vehicle(1)),
            listOf(fuel(day, 500.0, 1, trip = 200.0, economy = 40.0), fuel(day, 300.0, 1, trip = 200.0, economy = 50.0)),
            listOf(expense(day, 200.0, 1), expense(day, 90.0, 2))
        )
        assertEquals(listOf(1L, 2L), figures.map { it.vehicle.id })
        val (first, second) = figures
        assertEquals(400.0, first.distanceKm, 0.0)
        assertEquals(45.0, first.averageKmL, 0.0)
        assertEquals(1000.0, first.totalCost, 0.0)
        assertEquals(2.5, first.costPerKm, 0.0)
        assertEquals(90.0, second.totalCost, 0.0)
        assertEquals(0.0, second.costPerKm, 0.0) // no distance yet
    }
}

class TrendTest {
    @Test
    fun `a short history is left alone`() {
        val values = listOf(3.0, 1.0, 2.0)
        assertSame(values, Trend.condense(values, 3))
    }

    @Test
    fun `a long history becomes averages of equal stretches`() {
        assertEquals(listOf(0.5, 2.5, 4.5), Trend.condense(List(6) { it.toDouble() }, 3))
        for (size in intArrayOf(61, 119, 2000)) {
            val condensed = Trend.condense(List(size) { it.toDouble() }, 60)
            assertEquals(60, condensed.size)
            assertEquals(condensed.sorted(), condensed)
        }
    }
}
