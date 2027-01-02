package com.example.motolog.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.motolog.MainActivity
import com.example.motolog.R
import com.example.motolog.data.db.MotoLogDatabase
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.DocumentType
import com.example.motolog.data.repository.PreferencesRepository
import com.example.motolog.domain.dates.EpochDays
import com.example.motolog.domain.documents.ReminderStage
import com.example.motolog.domain.maintenance.MaintenanceScheduler

class MaintenanceWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val db = MotoLogDatabase.getInstance(context)
        val vehicles = db.vehicleDao().getAllVehiclesSync()
        // Says which vehicle a reminder is about, where there could be doubt.
        fun titleFor(vehicle: VehicleEntity, subject: String) =
            if (vehicles.size > 1) "$subject: ${vehicle.make} ${vehicle.model}" else "MotoLog: $subject"

        for (vehicle in vehicles) {
            for (task in db.maintenanceDao().getTasksForVehicleSync(vehicle.id)) {
                val (shouldAlert, message) = MaintenanceScheduler.shouldTriggerAlert(
                    task = task,
                    currentOdometerKm = vehicle.currentOdometerKm,
                    isStorageMode = vehicle.isStorageMode
                )

                if (shouldAlert && message != null) {
                    showNotification(null, task.id.toInt(), titleFor(vehicle, task.title), message)
                }
            }
        }

        // Without permission nothing would be seen, so the reminders wait instead of being used up.
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            val vehiclesById = vehicles.associateBy { it.id }
            val datePattern = PreferencesRepository(context).preferences.value.dateFormatPattern
            val today = EpochDays.of()
            for (document in db.documentDao().getAllDocumentsSync()) {
                val daysLeft = document.expiryEpochDay - today
                val stage = ReminderStage.of(daysLeft)
                if (stage.level <= document.remindedLevel) continue
                val vehicle = vehiclesById[document.vehicleId] ?: continue
                val date = EpochDays.format(document.expiryEpochDay, datePattern)
                val message = when {
                    daysLeft < 0 -> context.getString(R.string.docs_expired_on, date)
                    daysLeft == 0L -> context.getString(R.string.docs_expires_today, date)
                    else -> context.resources.getQuantityString(R.plurals.docs_expires_in, daysLeft.toInt(), daysLeft.toInt(), date)
                }
                showNotification(
                    TAG_DOCUMENT, document.id.toInt(), titleFor(vehicle, DocumentType.fromString(document.type).displayName), message
                )
                db.documentDao().setRemindedLevel(document.id, stage.level)
            }
        }

        return Result.success()
    }

    private fun showNotification(tag: String?, id: Int, title: String, message: String) {
        val channelId = "motolog_maintenance_alerts"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Maintenance Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Proactive maintenance threshold notifications"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(openApp)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(tag, id, notification)
    }

    private companion object {
        const val TAG_DOCUMENT = "document"
    }
}
