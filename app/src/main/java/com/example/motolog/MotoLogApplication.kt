package com.example.motolog

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.motolog.service.MaintenanceWorker
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MotoLogApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        setupGlobalCrashHandler()
        scheduleMaintenanceReminders()
    }

    /**
     * Proactive maintenance alerts run as a periodic background job (12h cadence).
     * Unique work with KEEP policy so re-enqueueing on every app start never duplicates it.
     */
    private fun scheduleMaintenanceReminders() {
        val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "motolog_maintenance_reminders",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun setupGlobalCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val stringWriter = StringWriter()
                val printWriter = PrintWriter(stringWriter)
                throwable.printStackTrace(printWriter)
                val stackTrace = stringWriter.toString()

                val timeStamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val report = buildString {
                    appendLine("=== MOTOLOG CRASH REPORT ===")
                    appendLine("Timestamp: $timeStamp")
                    appendLine("Manufacturer: ${Build.MANUFACTURER}")
                    appendLine("Model: ${Build.MODEL}")
                    appendLine("Device: ${Build.DEVICE}")
                    appendLine("Product: ${Build.PRODUCT}")
                    appendLine("Build Display: ${Build.DISPLAY}")
                    appendLine("OS Release: ${Build.VERSION.RELEASE}")
                    appendLine("SDK Int: ${Build.VERSION.SDK_INT}")
                    appendLine("Thread: ${thread.name} (id: ${thread.id})")
                    appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message}")
                    appendLine("--- Stacktrace ---")
                    appendLine(stackTrace)
                    appendLine("============================")
                }

                Log.e("MotoLogCrashHandler", report)

                // Persist crash log locally for diagnostics
                val crashFile = File(filesDir, "motolog_crash_report.txt")
                crashFile.writeText(report)
            } catch (e: Throwable) {
                Log.e("MotoLogCrashHandler", "Failed to write crash report", e)
            } finally {
                // Hand over to system or default handler
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
