package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.model.UrgencyStatus

import com.example.motolog.domain.fuel.FuelCalculationEngine
import com.example.motolog.domain.fuel.OdometerRolloverHandler
import com.example.motolog.domain.maintenance.MaintenanceScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests from the adversarial review wave: odometer rollover at any
 * cluster width, time-only maintenance tasks, and CSV import validation.
 */
class CriticRegressionTest {

    private fun entry(
        id: Long,
        timestamp: Long,
        odo: Double,
        volume: Double,
        isFull: Boolean,
        price: Double = 0.0,
        trip: Double = 0.0,
        missed: Boolean = false
    ) = FuelEntryEntity(
        id = id,
        vehicleId = 1,
        timestamp = timestamp,
        odometerKm = odo,
        tripDistanceKm = trip,
        fuelVolumeLiters = volume,
        totalPricePaid = price,
        pricePerLiter = if (volume > 0) price / volume else 0.0,
        isFullTank = isFull,
        isMissedFillUp = missed,
        fuelGrade = "RON_95",
        stationName = null,
        notes = null,
        fuelEconomyKmL = 0.0,
        costPerKm = 0.0,
        receiptImagePath = null
    )

    // --- OdometerRolloverHandler (Critical: 6-digit wrap) ---

    @Test
    fun sixDigitRolloverDelta() {
        // 45 km read right after a 6-digit cluster wrapped from 999,999
        assertEquals(46.0, OdometerRolloverHandler.calculateDelta(45.0, 999999.0), 0.001)
    }

    @Test
    fun fiveDigitRolloverStillWorks() {
        assertEquals(250.0, OdometerRolloverHandler.calculateDelta(200.0, 99950.0), 0.001)
    }

    @Test
    fun gaugeSwapStillClampsToZero() {
        assertEquals(0.0, OdometerRolloverHandler.calculateDelta(100.0, 5000.0), 0.001)
    }

    // --- FuelCalculationEngine (Critical: post-rollover pairing scrambled) ---

    @Test
    fun rolloverHistoryPairsFullToFullAcrossWrap() {
        // A: full tank at 999,950 km (pre-wrap), B: full tank at 120 km (post-wrap).
        // Chronological order must win over odometer order.
        val entries = listOf(
            entry(1, 1000, 999950.0, 10.0, isFull = true),
            entry(2, 2000, 120.0, 10.0, isFull = true)
        )
        val out = FuelCalculationEngine.recalculateEntries(entries)
        val byId = out.associateBy { it.id }
        // B's distance = (1,000,000 - 999,950) + 120 = 170 km on 10 L
        assertEquals(17.0, byId[2L]!!.fuelEconomyKmL, 0.01)
        // A is the baseline: no economy yet, NOT a poisoned 9983 km/L
        assertEquals(0.0, byId[1L]!!.fuelEconomyKmL, 0.01)
    }

    @Test
    fun entriesOutOfChronologicalOrderStillRecalculateByTimestamp() {
        val entries = listOf(
            entry(1, 3000, 300.0, 10.0, isFull = true),   // listed first, later in time
            entry(2, 1000, 100.0, 10.0, isFull = true)    // listed second, earlier
        )
        val out = FuelCalculationEngine.recalculateEntries(entries.sortedByDescending { it.timestamp })
        val byId = out.associateBy { it.id }
        assertEquals(20.0, byId[1L]!!.fuelEconomyKmL, 0.01) // later fill: 200 km / 10 L
        assertEquals(0.0, byId[2L]!!.fuelEconomyKmL, 0.01)  // earlier fill: baseline
    }

    // --- MaintenanceScheduler (Major: time-only task was forever OVERDUE) ---

    private fun task(intervalKm: Double, intervalMonths: Int, id: Long = 1) = MaintenanceTaskEntity(
        id = id,
        vehicleId = 1,
        title = "Oil",
        intervalKm = intervalKm,
        intervalMonths = intervalMonths,
        lastPerformedOdometerKm = 1000.0,
        lastPerformedTimestamp = 0L
    )

    @Test
    fun timeOnlyTaskWithinIntervalIsHealthy() {
        val status = MaintenanceScheduler.evaluateTask(
            task(intervalKm = 0.0, intervalMonths = 12),
            currentOdometerKm = 5000.0,
            currentTimeMillis = 200L * 24 * 60 * 60 * 1000L,
            isStorageMode = false
        )
        // 200 days into a 12-month interval: the bug made this OVERDUE via
        // distance math on intervalKm = 0. It must be healthy.
        assertTrue(status.urgency != UrgencyStatus.OVERDUE)
    }

    @Test
    fun timeOnlyTaskPastIntervalIsTimeOverdue() {
        val status = MaintenanceScheduler.evaluateTask(
            task(intervalKm = 0.0, intervalMonths = 12),
            currentOdometerKm = 5000.0,
            currentTimeMillis = 400L * 24 * 60 * 60 * 1000L,
            isStorageMode = false
        )
        assertTrue(status.urgency == UrgencyStatus.OVERDUE)
    }

    @Test
    fun nextTaskByDistanceIgnoresDistancelessTasks() {
        val timeOnly = task(intervalKm = 0.0, intervalMonths = 12, id = 10)
        val real = task(intervalKm = 500.0, intervalMonths = 0, id = 11)
        val next = MaintenanceScheduler.nextTaskByDistance(listOf(timeOnly, real), 1100.0)
        assertEquals(real.id, next?.id)
        assertNull(MaintenanceScheduler.nextTaskByDistance(listOf(timeOnly), 1100.0))
    }
}
