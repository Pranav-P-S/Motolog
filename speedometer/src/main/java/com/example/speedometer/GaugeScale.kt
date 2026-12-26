package com.example.speedometer

import kotlin.math.abs

private val STEPS = intArrayOf(2, 5, 10, 20, 25, 30, 40, 50, 100)

/** The numbers printed around a dial running from 0 to [max]. No Android types, so it is unit-tested. */
class GaugeScale(val max: Int) {
    /** Prefers a step that divides [max] into about six parts; otherwise the dial ends on an uneven part. */
    val step = STEPS.filter { max % it == 0 && max / it in 4..8 }.minByOrNull { abs(max / it - 6) }
        ?: STEPS.first { it * 8 >= max }

    /** Always starts at 0 and ends at [max], leaving out a number that would crowd the last one. */
    val labels = (0..max step step).filter { max - it >= 0.6 * step } + max

    companion object {
        val RANGE = 10..500
    }
}
