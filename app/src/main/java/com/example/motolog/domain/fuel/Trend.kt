package com.example.motolog.domain.fuel

object Trend {
    /** [values] themselves if there are at most [max], else [max] averages over equal stretches, in order. */
    fun condense(values: List<Double>, max: Int): List<Double> {
        if (values.size <= max) return values
        return List(max) { index ->
            val from = (index.toLong() * values.size / max).toInt()
            val to = ((index + 1L) * values.size / max).toInt()
            values.subList(from, to).average()
        }
    }
}
