package com.example.speedometer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent

/** Keeps the process and its GPS access alive while a trip runs. All the work is in [Tracker]. */
class TrackService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification()) // always, even to stop: Android requires it after every start request
        if (App.tracker.state == State.IDLE) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.trip_recording), NotificationManager.IMPORTANCE_LOW)
        )
        val recording = App.tracker.state == State.RECORDING
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_gauge)
            .setContentTitle(getString(if (recording) R.string.recording else R.string.paused))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE
                )
            )
            // The system runs this clock, so the notification never needs updating.
            .setUsesChronometer(recording)
            .setShowWhen(recording)
            .setWhen(System.currentTimeMillis() - App.tracker.elapsed)
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val CHANNEL = "trip"
    }
}
