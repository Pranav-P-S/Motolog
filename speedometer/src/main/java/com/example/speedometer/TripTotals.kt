package com.example.speedometer

import java.util.Calendar

/** Distance covered and trips started since some moment. */
class TripTotals(val metres: Double, val count: Int) {
    companion object {
        /** This week, month and year, up to now. [now] also decides the time zone and the first day of the week. */
        fun of(trips: List<Trip>, now: Calendar): List<TripTotals> =
            listOf(Calendar.DAY_OF_WEEK, Calendar.DAY_OF_MONTH, Calendar.DAY_OF_YEAR).map { field ->
                val from = startOf(field, now)
                val since = trips.filter { it.start >= from }
                TripTotals(since.sumOf { it.distance }, since.size)
            }

        private fun startOf(field: Int, now: Calendar): Long {
            val day = now.clone() as Calendar
            for (f in intArrayOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) day[f] = 0
            if (field == Calendar.DAY_OF_WEEK) {
                day.add(Calendar.DAY_OF_MONTH, -Math.floorMod(day[field] - day.firstDayOfWeek, 7))
            } else {
                day[field] = 1
            }
            return day.timeInMillis
        }
    }
}
