package com.example.motolog.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.motolog.data.db.MotoLogDatabase
import com.example.motolog.domain.maintenance.MaintenanceScheduler

class MaintenanceWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val db = MotoLogDatabase.getInstance(context)
        val vehicleDao = db.vehicleDao()
        val maintenanceDao = db.maintenanceDao()

        val latestVehicle = vehicleDao.getLatestVehicle() ?: return Result.success()
        val tasks = maintenanceDao.getTasksForVehicleSync(latestVehicle.id)

        for (task in tasks) {
            val (shouldAlert, message) = MaintenanceScheduler.shouldTriggerAlert(
                task = task,
                currentOdometerKm = latestVehicle.currentOdometerKm,
                isStorageMode = latestVehicle.isStorageMode
            )

            if (shouldAlert && message != null) {
                showNotification(task.id.toInt(), task.title, message)
            }
        }

        return Result.success()
    }

    private fun showNotification(id: Int, title: String, message: String) {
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

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("MotoLog: $title")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(id, notification)
    }
}
