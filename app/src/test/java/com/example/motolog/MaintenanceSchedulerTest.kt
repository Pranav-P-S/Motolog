package com.example.motolog

import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.MotoLogDatabase
import com.example.motolog.data.model.UrgencyStatus
import com.example.motolog.domain.maintenance.MaintenanceScheduler
import org.junit.Assert.*
import org.junit.Test

class MaintenanceSchedulerTest {

    @Test
    fun testDefaultTenMaintenanceTasks() {
        val defaultTasks = MotoLogDatabase.getDefaultMaintenanceTasks(vehicleId = 1, baseOdometerKm = 0.0)
        assertEquals(10, defaultTasks.size)

        val taskTitles = defaultTasks.map { it.title }.toSet()
        val expected = setOf(
            "Front Brake",
            "Back Brake",
            "Engine Oil",
            "Front Brake Fluid",
            "Back Brake Fluid",
            "Chain Oil/Lube",
            "Air Filter",
            "Coolant",
            "Clutch",
            "Tires"
        )
        assertEquals(expected, taskTitles)
    }

    @Test
    fun testUrgencyTransitions() {
        val task = MaintenanceTaskEntity(
            vehicleId = 1,
            title = "Engine Oil",
            intervalKm = 5000.0,
            intervalMonths = 6,
            lastPerformedOdometerKm = 10000.0,
            lastPerformedTimestamp = System.currentTimeMillis()
        )

        // 1. Healthy: 12,000 km (2,000 km traveled out of 5,000 km)
        val healthyStatus = MaintenanceScheduler.evaluateTask(task, currentOdometerKm = 12000.0)
        assertEquals(UrgencyStatus.HEALTHY, healthyStatus.urgency)
        assertEquals(3000.0, healthyStatus.remainingDistanceKm, 0.001)

        // 2. Near Service: 14,850 km (150 km remaining <= 200 km threshold)
        val nearStatus = MaintenanceScheduler.evaluateTask(task, currentOdometerKm = 14850.0)
        assertEquals(UrgencyStatus.NEAR_SERVICE, nearStatus.urgency)
        assertEquals(150.0, nearStatus.remainingDistanceKm, 0.001)

        // 3. Overdue: 15,100 km (past 15,000 km threshold)
        val overdueStatus = MaintenanceScheduler.evaluateTask(task, currentOdometerKm = 15100.0)
        assertEquals(UrgencyStatus.OVERDUE, overdueStatus.urgency)
        assertTrue(overdueStatus.remainingDistanceKm < 0.0)
    }

    @Test
    fun testSeasonalStorageModeSuppression() {
        val sixMonthsAgo = System.currentTimeMillis() - (7L * 30L * 24L * 60L * 60L * 1000L) // 7 months ago
        val task = MaintenanceTaskEntity(
            vehicleId = 1,
            title = "Brake Fluid",
            intervalKm = 20000.0,
            intervalMonths = 6,
            lastPerformedOdometerKm = 1000.0,
            lastPerformedTimestamp = sixMonthsAgo
        )

        // Without storage mode: time has expired (> 6 months), so urgency is OVERDUE
        val normalStatus = MaintenanceScheduler.evaluateTask(
            task = task,
            currentOdometerKm = 2000.0, // distance still healthy
            isStorageMode = false
        )
        assertEquals(UrgencyStatus.OVERDUE, normalStatus.urgency)

        // WITH storage mode: time-based reminders are paused/suppressed, distance is healthy -> status is HEALTHY!
        val storageStatus = MaintenanceScheduler.evaluateTask(
            task = task,
            currentOdometerKm = 2000.0,
            isStorageMode = true
        )
        assertEquals(UrgencyStatus.HEALTHY, storageStatus.urgency)

        // Alert trigger is suppressed
        val (shouldAlert, _) = MaintenanceScheduler.shouldTriggerAlert(
            task = task,
            currentOdometerKm = 2000.0,
            isStorageMode = true
        )
        assertFalse(shouldAlert)
    }

    @Test
    fun testDistanceOnlyTaskIsNeverTimeOverdue() {
        // intervalMonths = 0 means the task is distance-based only; the time component
        // must be ignored entirely instead of flagging the task overdue forever.
        val task = MaintenanceTaskEntity(
            vehicleId = 1,
            title = "Chain Lube",
            intervalKm = 800.0,
            intervalMonths = 0,
            lastPerformedOdometerKm = 1000.0,
            lastPerformedTimestamp = 0L // ages ago: must NOT matter
        )

        val healthyStatus = MaintenanceScheduler.evaluateTask(task, currentOdometerKm = 1200.0)
        assertEquals(UrgencyStatus.HEALTHY, healthyStatus.urgency)

        val overdueStatus = MaintenanceScheduler.evaluateTask(task, currentOdometerKm = 1900.0)
        assertEquals(UrgencyStatus.OVERDUE, overdueStatus.urgency)
    }

    @Test
    fun testNextTaskByDistancePicksClosestToThreshold() {
        val tasks = listOf(
            MaintenanceTaskEntity(id = 1, vehicleId = 1, title = "Engine Oil", intervalKm = 5000.0, lastPerformedOdometerKm = 10000.0),
            MaintenanceTaskEntity(id = 2, vehicleId = 1, title = "Chain Lube", intervalKm = 800.0, lastPerformedOdometerKm = 10700.0),
            MaintenanceTaskEntity(id = 3, vehicleId = 1, title = "Air Filter", intervalKm = 10000.0, lastPerformedOdometerKm = 6000.0)
        )

        // Odometer 11,000: Oil 4,000 km remaining, Chain 500 km, Air Filter 5,000 km -> Chain is next
        assertEquals(2L, MaintenanceScheduler.nextTaskByDistance(tasks, currentOdometerKm = 11000.0)!!.id)

        // Odometer 15,500: Oil -550, Chain -4,000 (most overdue), Air Filter 500 -> Chain still first
        assertEquals(2L, MaintenanceScheduler.nextTaskByDistance(tasks, currentOdometerKm = 15500.0)!!.id)
    }

    @Test
    fun testNearServiceByRelativeThresholdTriggersAlert() {
        // Large interval: 15% threshold (300 km) exceeds the flat 200 km threshold
        val task = MaintenanceTaskEntity(
            vehicleId = 1,
            title = "Coolant",
            intervalKm = 2000.0,
            intervalMonths = 0,
            lastPerformedOdometerKm = 0.0,
            lastPerformedTimestamp = System.currentTimeMillis()
        )

        val (shouldAlert, message) = MaintenanceScheduler.shouldTriggerAlert(
            task = task,
            currentOdometerKm = 1750.0 // 250 km remaining: > 200 flat, but <= 300 relative
        )
        assertTrue(shouldAlert)
        assertTrue(message!!.contains("250 km"))
    }
}
