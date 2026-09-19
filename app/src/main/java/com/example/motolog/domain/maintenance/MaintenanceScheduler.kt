package com.example.motolog.domain.maintenance

import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.model.UrgencyStatus
import java.util.concurrent.TimeUnit

data class MaintenanceTaskStatus(
    val task: MaintenanceTaskEntity,
    val remainingDistanceKm: Double,
    val remainingDays: Long,
    val urgency: UrgencyStatus,
    val progressPercent: Float
)

data class StoragePrepChecklist(
    val fuelStabilizer: Boolean = false,
    val batteryTender: Boolean = false,
    val tyreOverinflation: Boolean = false
)

object MaintenanceScheduler {

    /**
     * Evaluates the status, urgency, and progress of a task.
     * Tasks with intervalMonths <= 0 are distance-only: the time component is ignored entirely.
     * When isStorageMode is true, time-based countdowns are paused/suppressed.
     */
    fun evaluateTask(
        task: MaintenanceTaskEntity,
        currentOdometerKm: Double,
        currentTimeMillis: Long = System.currentTimeMillis(),
        isStorageMode: Boolean = false
    ): MaintenanceTaskStatus {
        val distanceTraveled = currentOdometerKm - task.lastPerformedOdometerKm
        val remainingDistance = task.intervalKm - distanceTraveled

        val hasTimeInterval = task.intervalMonths > 0
        val intervalMillis = task.intervalMonths.toLong() * 30L * 24L * 60L * 60L * 1000L
        val elapsedMillis = currentTimeMillis - task.lastPerformedTimestamp
        val remainingMillis = intervalMillis - elapsedMillis
        val remainingDays = TimeUnit.MILLISECONDS.toDays(remainingMillis)

        // Calculate progress percentage (0.0 to 1.0+)
        val distanceProgress = if (task.intervalKm > 0) (distanceTraveled / task.intervalKm).toFloat() else 0f
        val timeProgress = if (hasTimeInterval && !isStorageMode) (elapsedMillis.toFloat() / intervalMillis.toFloat()) else 0f
        val maxProgress = maxOf(distanceProgress, timeProgress).coerceAtLeast(0f)

        // Urgency logic:
        // Overdue: remaining distance <= 0 OR (time expired AND interval has a time component AND not in storage mode)
        // Near service: remaining distance <= 200 km (or <= 15% of interval) OR (remaining days <= 14 AND not in storage mode)
        // Healthy: otherwise
        // intervalKm == 0 means the task has NO distance component: without
        // this guard a time-only task reports OVERDUE forever (0 - traveled <= 0).
        val hasDistanceInterval = task.intervalKm > 0
        val isDistanceOverdue = hasDistanceInterval && remainingDistance <= 0.0
        val isTimeOverdue = hasTimeInterval && !isStorageMode && remainingDays <= 0

        val isDistanceNear = hasDistanceInterval &&
            (remainingDistance <= 200.0 || (remainingDistance <= task.intervalKm * 0.15))
        val isTimeNear = hasTimeInterval && !isStorageMode && remainingDays <= 14

        val urgency = when {
            isDistanceOverdue || isTimeOverdue -> UrgencyStatus.OVERDUE
            isDistanceNear || isTimeNear -> UrgencyStatus.NEAR_SERVICE
            else -> UrgencyStatus.HEALTHY
        }

        return MaintenanceTaskStatus(
            task = task,
            remainingDistanceKm = remainingDistance,
            remainingDays = if (!hasTimeInterval || isStorageMode) Long.MAX_VALUE else remainingDays,
            urgency = urgency,
            progressPercent = maxProgress
        )
    }

    /**
     * Determines whether a proactive push notification should be triggered for a task.
     * Storage mode completely suppresses time-based notifications.
     */
    fun shouldTriggerAlert(
        task: MaintenanceTaskEntity,
        currentOdometerKm: Double,
        currentTimeMillis: Long = System.currentTimeMillis(),
        isStorageMode: Boolean = false
    ): Pair<Boolean, String?> {
        val status = evaluateTask(task, currentOdometerKm, currentTimeMillis, isStorageMode)
        return when (status.urgency) {
            UrgencyStatus.OVERDUE -> {
                Pair(true, "OVERDUE: ${task.title} is overdue for service!")
            }
            UrgencyStatus.NEAR_SERVICE -> {
                val distanceThreshold = maxOf(200.0, task.intervalKm * 0.15)
                if (status.remainingDistanceKm <= distanceThreshold) {
                    Pair(true, "PROACTIVE: ${task.title} due in ${status.remainingDistanceKm.toInt()} km.")
                } else if (!isStorageMode && status.remainingDays <= 14) {
                    Pair(true, "PROACTIVE: ${task.title} due in ${status.remainingDays} days.")
                } else {
                    Pair(false, null)
                }
            }
            UrgencyStatus.HEALTHY -> Pair(false, null)
        }
    }

    /**
     * Picks the task that is closest to its distance-based service threshold.
     * Shared by the home screen widget and notification worker.
     */
    fun nextTaskByDistance(
        tasks: List<MaintenanceTaskEntity>,
        currentOdometerKm: Double
    ): MaintenanceTaskEntity? {
        // Time-only tasks have no meaningful "km to next service": exclude them
        // from the distance-ranked pick (they'd always sort as most-negative).
        val distanceTasks = tasks.filter { it.intervalKm > 0 }
        return distanceTasks.minByOrNull { task ->
            task.intervalKm - (currentOdometerKm - task.lastPerformedOdometerKm)
        }
    }
}
