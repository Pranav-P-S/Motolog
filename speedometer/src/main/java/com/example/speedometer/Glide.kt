package com.example.speedometer

import kotlin.math.abs
import kotlin.math.exp

/**
 * Carries a value smoothly to a target that changes now and then, like a needle on a damped spring: it speeds
 * up and slows down without a jolt, even if the target moves on before it arrives, and never passes the target.
 * [rate] is per second; the value has all but arrived after 6 / [rate] seconds. No Android types, so it is
 * unit-tested.
 */
class Glide(private val rate: Float, private val tolerance: Float) {
    var value = 0f
        private set
    var target = 0f
    private var speed = 0f // per second

    val resting get() = value == target && speed == 0f

    /** Moves on by [ms]. */
    fun step(ms: Float) {
        val seconds = ms / 1000
        val gap = value - target
        val pull = (speed + rate * gap) * seconds
        val fade = exp(-rate * seconds)
        value = target + (gap + pull) * fade
        speed = (speed - rate * pull) * fade
        val passed = gap * (value - target) <= 0 // it was fast, and the new target is close
        if (passed || abs(value - target) < tolerance && abs(speed) < tolerance * rate) finish()
    }

    /** Goes straight to the target. */
    fun finish() {
        value = target
        speed = 0f
    }
}
