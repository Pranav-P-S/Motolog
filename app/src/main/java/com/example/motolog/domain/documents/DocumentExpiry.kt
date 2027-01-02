package com.example.motolog.domain.documents

import com.example.motolog.data.model.UrgencyStatus

/** Each reminder is shown once per expiry date; a later stage has a higher level. */
enum class ReminderStage(val level: Int, private val withinDays: Long) {
    NONE(0, Long.MAX_VALUE),
    MONTH(1, 30),
    WEEK(2, 7),
    TOMORROW(3, 1),
    EXPIRED(4, -1);

    companion object {
        fun of(daysLeft: Long): ReminderStage = entries.last { daysLeft <= it.withinDays }
    }
}

/** Documents are valid through their expiry date and expired from the day after. */
object DocumentExpiry {
    fun urgency(daysLeft: Long): UrgencyStatus = when (ReminderStage.of(daysLeft)) {
        ReminderStage.EXPIRED -> UrgencyStatus.OVERDUE
        ReminderStage.NONE -> UrgencyStatus.HEALTHY
        else -> UrgencyStatus.NEAR_SERVICE
    }
}
