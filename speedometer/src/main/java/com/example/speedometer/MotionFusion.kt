package com.example.speedometer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A GPS fix, reduced to what motion needs. [course] is in radians clockwise from north, null when standing. */
class MotionFix(val nanos: Long, val speed: Float, val course: Double?)

/** Mean horizontal acceleration in m/s², and the course half-way through, against which to read it. */
class HorizontalAccel(val east: Float, val north: Float, val course: Double?)

/** Turns a phone-frame vector into the level frame. [r] is Android's row-major phone-to-level matrix. */
fun rotate(r: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
    out[0] = r[0] * x + r[1] * y + r[2] * z
    out[1] = r[3] * x + r[4] * y + r[5] * z
    out[2] = r[6] * x + r[7] * y + r[8] * z
}

/**
 * Joins levelled motion samples with GPS fixes: aligns the two, and carries on between and beyond fixes.
 * Plain Kotlin and driven only by its inputs, so whole rides can be simulated in tests.
 */
class MotionFusion {
    val aligner = CourseAligner()
    val reckoner = DeadReckoner()
    private val stillness = StillnessDetector()

    // The last few seconds of samples. Fixes arrive late, so they are matched to samples by time.
    private val times = LongArray(HISTORY)
    private val xs = FloatArray(HISTORY)
    private val ys = FloatArray(HISTORY)
    private val turns = FloatArray(HISTORY)
    private val stills = BooleanArray(HISTORY)
    private var count = 0L

    private var fix: MotionFix? = null
    private var turnRate = 0f
    private var bias = 0.0 // m/s² along the course that GPS does not confirm: slope, tilt and sensor error

    /** [rate] in rad/s about the vertical, anticlockwise from above as Android reports it. */
    fun onTurn(rate: Float) {
        turnRate = rate
    }

    /** Acceleration without gravity, in the level frame. [hasFix] tells whether the last fix is still current. */
    fun onAccel(nanos: Long, x: Float, y: Float, z: Float, hasFix: Boolean) {
        val previous = if (count > 0) times[index(count - 1)] else nanos
        val dt = (nanos - previous) / 1e9
        if (dt < 0) return
        stillness.add(x, y, z, dt.coerceAtMost(MAX_STEP), fix?.speed?.takeIf { hasFix })
        val i = index(count++)
        times[i] = nanos
        xs[i] = x
        ys[i] = y
        turns[i] = turnRate
        stills[i] = stillness.still
        if (fix != null && dt > 0) advance(i, dt)
    }

    /**
     * Takes a fix good enough to measure by. Returns the mean acceleration since the one before, once the
     * frames are aligned, and restarts the dead reckoning from here.
     */
    fun onFix(new: MotionFix): HorizontalAccel? {
        val old = fix
        fix = new
        val seconds = if (old == null) 0.0 else (new.nanos - old.nanos) / 1e9
        var accel: HorizontalAccel? = null
        if (old != null && seconds in MIN_INTERVAL..MAX_INTERVAL) {
            val change = integrate(old.nanos, new.nanos)
            val from = velocity(old)
            val to = velocity(new)
            if (change != null && from != null && to != null) {
                aligner.observe(to.first - from.first, to.second - from.second, change.first, change.second, seconds)
                if (aligner.aligned) {
                    val east = east(change.first, change.second) / seconds
                    val north = north(change.first, change.second) / seconds
                    val course = middle(old.course, new.course)
                    accel = HorizontalAccel(east.toFloat(), north.toFloat(), course)
                    learnBias(old, new, east, north, seconds)
                }
            }
        }
        reckoner.restart(new.nanos, new.speed.toDouble(), new.course)
        replay(new.nanos)
        return accel
    }

    /** Forgets everything tied to a stretch of recording. */
    fun reset() {
        aligner.reset()
        reckoner.reset()
        count = 0
        fix = null
        turnRate = 0f
        bias = 0.0
    }

    private fun learnBias(old: MotionFix, new: MotionFix, east: Double, north: Double, seconds: Double) {
        // In a bend the slightest misalignment passes cornering off as acceleration, so learn on the straights.
        if (old.course == null || new.course == null) return
        if (abs(wrapAngle(new.course - old.course)) > MAX_BEND * seconds) return
        val course = middle(old.course, new.course)!!
        val felt = east * sin(course) + north * cos(course)
        val real = (new.speed - old.speed) / seconds
        bias = (bias + seconds / BIAS_MEMORY * (felt - real - bias)).coerceIn(-MAX_BIAS, MAX_BIAS)
    }

    private fun middle(a: Double?, b: Double?) = if (a == null || b == null) b ?: a else a + wrapAngle(b - a) / 2

    private fun advance(i: Int, dt: Double) {
        if (!aligner.aligned || dt > MAX_STEP) return
        val course = reckoner.course
        val x = xs[i].toDouble()
        val y = ys[i].toDouble()
        val along = east(x, y) * sin(course) + north(x, y) * cos(course) - bias
        reckoner.step(dt, along, -turns[i].toDouble(), stills[i])
    }

    /** Catches up with the samples that arrived while the fix was on its way. */
    private fun replay(since: Long) {
        var n = oldest()
        while (n < count) {
            val i = index(n)
            if (times[i] > since) {
                val before = if (n > oldest()) maxOf(times[index(n - 1)], since) else since
                advance(i, (times[i] - before) / 1e9)
            }
            n++
        }
    }

    /** Velocity change in the sensor frame between two times, or null if samples are missing. */
    private fun integrate(from: Long, to: Long): Pair<Double, Double>? {
        var x = 0.0
        var y = 0.0
        var covered = 0L
        for (n in oldest() + 1 until count) {
            val i = index(n)
            val start = maxOf(times[index(n - 1)], from)
            val end = minOf(times[i], to)
            if (end <= start) continue
            if (end - start > MAX_STEP * 1e9) return null
            val dt = (end - start) / 1e9
            x += xs[i] * dt
            y += ys[i] * dt
            covered += end - start
        }
        return if (covered >= 0.9 * (to - from)) x to y else null
    }

    private fun velocity(fix: MotionFix): Pair<Double, Double>? = when {
        fix.speed < MIN_SPEED -> 0.0 to 0.0
        fix.course != null -> fix.speed * sin(fix.course) to fix.speed * cos(fix.course)
        else -> null
    }

    private fun east(x: Double, y: Double) = x * cos(aligner.offset) - y * sin(aligner.offset)
    private fun north(x: Double, y: Double) = x * sin(aligner.offset) + y * cos(aligner.offset)
    private fun oldest() = maxOf(0, count - HISTORY)
    private fun index(n: Long) = (n % HISTORY).toInt()

    private companion object {
        const val HISTORY = 1024 // about 20 s at 50 Hz, 5 s on phones that insist on 200 Hz
        const val MAX_STEP = 0.25 // s between samples; more means the sensors were asleep
        const val MIN_INTERVAL = 0.2 // s between fixes
        const val MAX_INTERVAL = 3.0
        const val BIAS_MEMORY = 30.0 // s
        const val MAX_BIAS = 0.8 // m/s²
        const val MAX_BEND = 0.06 // rad/s, a little above the noise in GPS courses
    }
}
