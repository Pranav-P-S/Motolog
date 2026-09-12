package com.example.motolog.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.motolog.MainActivity
import com.example.motolog.R
import com.example.motolog.data.db.MotoLogDatabase
import com.example.motolog.domain.maintenance.MaintenanceScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MotoLogAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // Hold the broadcast open until the async DB read finishes, otherwise the
        // process can be killed mid-update and the widget keeps stale data.
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = MotoLogDatabase.getInstance(context)
                val vehicle = db.vehicleDao().getLatestVehicle()
                val tasks = if (vehicle != null) db.maintenanceDao().getTasksForVehicleSync(vehicle.id) else emptyList()

                val nextTask = vehicle?.let { MaintenanceScheduler.nextTaskByDistance(tasks, it.currentOdometerKm) }

                val views = RemoteViews(context.packageName, R.layout.widget_motolog)

                if (vehicle != null) {
                    views.setTextViewText(R.id.widget_vehicle_title, "${vehicle.year} ${vehicle.make} ${vehicle.model}")
                    views.setTextViewText(R.id.widget_odometer_text, context.getString(R.string.widget_odometer_value, vehicle.currentOdometerKm.toInt()))
                } else {
                    views.setTextViewText(R.id.widget_vehicle_title, context.getString(R.string.widget_tap_to_add))
                    views.setTextViewText(R.id.widget_odometer_text, context.getString(R.string.widget_odometer_placeholder))
                }

                if (nextTask != null && vehicle != null) {
                    val remainingKm = (nextTask.intervalKm - (vehicle.currentOdometerKm - nextTask.lastPerformedOdometerKm)).toInt()
                    views.setTextViewText(
                        R.id.widget_next_service_text,
                        if (remainingKm >= 0) context.getString(R.string.widget_next_km, nextTask.title, remainingKm)
                        else context.getString(R.string.widget_next_overdue, nextTask.title, -remainingKm)
                    )
                } else {
                    views.setTextViewText(R.id.widget_next_service_text, context.getString(R.string.widget_all_clear))
                }

                // Click to open app
                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                views.setOnClickPendingIntent(R.id.widget_vehicle_title, pendingIntent)

                for (widgetId in appWidgetIds) {
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        fun sendUpdateBroadcast(context: Context) {
            val intent = Intent(context, MotoLogAppWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            }
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, MotoLogAppWidgetProvider::class.java)
            )
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            context.sendBroadcast(intent)
        }
    }
}
