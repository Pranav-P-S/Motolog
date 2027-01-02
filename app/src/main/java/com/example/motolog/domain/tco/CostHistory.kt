package com.example.motolog.domain.tco

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import java.util.Calendar

/** What one month or year cost. [start] is the first moment of it. */
data class CostPeriod(val start: Long, val fuel: Double, val other: Double) {
    val total get() = fuel + other
}

enum class CostInterval(internal val field: Int, internal val longest: Int) {
    MONTH(Calendar.MONTH, 12),
    YEAR(Calendar.YEAR, 6)
}

object CostHistory {
    /**
     * Cost per month or year, oldest first and ending with the current one. Starts at the first record,
     * but no further back than 12 months or 6 years. Empty when nothing was recorded in that time.
     */
    fun of(
        fuelEntries: List<FuelEntryEntity>,
        expenses: List<TcoExpenseEntity>,
        interval: CostInterval,
        now: Calendar = Calendar.getInstance()
    ): List<CostPeriod> {
        val start = now.clone() as Calendar
        if (interval == CostInterval.YEAR) start[Calendar.DAY_OF_YEAR] = 1 else start[Calendar.DAY_OF_MONTH] = 1
        for (f in intArrayOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) start[f] = 0
        start.add(interval.field, 1 - interval.longest)

        return List(interval.longest) {
            val from = start.timeInMillis
            start.add(interval.field, 1)
            val span = from until start.timeInMillis
            CostPeriod(
                start = from,
                fuel = fuelEntries.sumOf { if (it.timestamp in span) it.totalPricePaid else 0.0 },
                other = expenses.sumOf { if (it.timestamp in span) it.amount else 0.0 }
            )
        }.dropWhile { it.total == 0.0 }
    }
}
