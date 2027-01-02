package com.example.speedometer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent

/** Keeps the process and its GPS access alive while a trip runs. All the work is in [Tracker]. */
class TrackService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(this)) // always, even to stop: Android requires it after every start request
        if (App.tracker.state == State.IDLE) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "trip"

        /** Shows an automatic pause or its end. Needs no service start, which Android may refuse in the background. */
        fun update(context: Context) =
            context.getSystemService(NotificationManager::class.java).notify(1, notification(context))

        private fun notification(context: Context): Notification = with(context) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.trip_recording), NotificationManager.IMPORTANCE_LOW)
            )
            val tracker = App.tracker
            val running = tracker.state == State.RECORDING && !tracker.autoPaused
            val title = if (running) R.string.recording else if (tracker.autoPaused) R.string.auto_paused else R.string.paused
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_gauge)
                .setContentTitle(getString(title))
                .setContentIntent(
                    PendingIntent.getActivity(
                        this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE
                    )
                )
                // The system runs this clock, so the notification only changes when the trip pauses or resumes.
                .setUsesChronometer(running)
                .setShowWhen(running)
                .setWhen(System.currentTimeMillis() - tracker.elapsed)
                .setOngoing(true)
                .build()
        }
    }
}
