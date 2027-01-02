package com.example.motolog.domain.dates

import java.util.Calendar
import java.util.TimeZone

/** Calendar days counted from 1970-01-01, free of time zones. Date pickers speak of them as midnight UTC. */
object EpochDays {
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    private val UTC = TimeZone.getTimeZone("UTC")

    /** The date at a moment, where the phone is. */
    fun of(timestamp: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Long =
        Math.floorDiv(timestamp + zone.getOffset(timestamp), DAY_MILLIS)

    fun toUtcMillis(epochDay: Long): Long = epochDay * DAY_MILLIS

    fun fromUtcMillis(millis: Long): Long = Math.floorDiv(millis, DAY_MILLIS)

    /** Moves a moment to another date, keeping its time of day. */
    fun withDay(timestamp: Long, epochDay: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val day = Calendar.getInstance(UTC).apply { timeInMillis = toUtcMillis(epochDay) }
        return Calendar.getInstance(zone).apply {
            timeInMillis = timestamp
            set(day[Calendar.YEAR], day[Calendar.MONTH], day[Calendar.DAY_OF_MONTH])
        }.timeInMillis
    }

    fun format(epochDay: Long, pattern: String): String =
        java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).apply { timeZone = UTC }
            .format(java.util.Date(toUtcMillis(epochDay)))
}
