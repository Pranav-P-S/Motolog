package com.example.speedometer

/** Notices from GPS fixes when a ride stands still and when it moves on. Times are in ms on any steady clock. */
class AutoPause {
    var paused = false
        private set
    private var stillSince = NEVER
    private var lastStill = NEVER

    /** Returns the moment from which the trip's clock should stop or run again, or null if nothing changes. */
    fun onFix(speed: Float, at: Long): Long? {
        if (speed < MIN_SPEED) {
            // Nobody knows what happened while there were no fixes, so start counting afresh.
            if (stillSince == NEVER || at - lastStill > MAX_GAP) stillSince = at
            lastStill = at
            if (paused || at - stillSince < DELAY) return null
            paused = true
            return stillSince
        }
        if (!paused) {
            stillSince = NEVER
            return null
        }
        if (speed < RESUME_SPEED) return null // could still be GPS wandering
        paused = false
        stillSince = NEVER
        return lastStill
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2
        const val DELAY = 5000L
        const val MAX_GAP = 5000L
        const val RESUME_SPEED = 1f // m/s
    }
}
