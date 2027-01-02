package com.example.speedometer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** One estimated position: metres east and north of the last fix, and when and how fast. */
class GapPoint(val east: Double, val north: Double, val millis: Long, val speed: Float)

/** The estimated way from the fix at [startNanos] onwards. */
class Gap(val startNanos: Long, val points: List<GapPoint>) {
    /**
     * Bends the path so it ends at the given fix, spreading the error evenly along it.
     * Null when the estimate was too far off to trust; the straight line between the fixes is safer then.
     */
    fun fitTo(east: Double, north: Double): Gap? {
        val length = length(points)
        val end = points.lastOrNull() ?: return null
        val errorEast = east - end.east
        val errorNorth = north - end.north
        if (hypot(errorEast, errorNorth) > maxOf(MAX_ERROR, MAX_ERROR_SHARE * length)) return null
        var travelled = 0.0
        var previous: GapPoint? = null
        return Gap(startNanos, points.map {
            travelled += hypot(it.east - (previous?.east ?: 0.0), it.north - (previous?.north ?: 0.0))
            previous = it
            val share = if (length > 0) travelled / length else 1.0
            GapPoint(it.east + errorEast * share, it.north + errorNorth * share, it.millis, it.speed)
        })
    }

    val length get() = length(points)

    private companion object {
        const val MAX_ERROR = 30.0 // metres
        const val MAX_ERROR_SHARE = 0.35

        fun length(points: List<GapPoint>): Double {
            var east = 0.0
            var north = 0.0
            return points.sumOf { p -> hypot(p.east - east, p.north - north).also { east = p.east; north = p.north } }
        }
    }
}

/**
 * Carries speed and course on from the last fix using acceleration along the course and the rate of turn.
 * A vehicle moves where it points, so sideways acceleration is never integrated: that alone removes most drift.
 */
class DeadReckoner {
    var speed = 0.0 // m/s
        private set
    var course = 0.0 // radians clockwise from north
        private set
    var east = 0.0
        private set
    var north = 0.0
        private set
    var distance = 0.0
        private set
    var seconds = 0.0
        private set
    var startNanos = 0L
        private set
    private val points = ArrayList<GapPoint>()
    private var sincePoint = 0.0
    private var maxSpeed = 0.0

    /** Seconds after which the estimate stops moving, because drift would make it worthless. */
    var limit = 60.0
    val expired get() = seconds >= limit

    /** False until a moving fix has given a course. */
    var ready = false
        private set

    val gap get() = Gap(startNanos, points + GapPoint(east, north, millis, speed.toFloat()))
    private val millis get() = (seconds * 1000).toLong()

    /** Restarts from a fix. A standing vehicle has no GPS course, so the one turned to so far is kept. */
    fun restart(nanos: Long, speed: Double, course: Double?) {
        startNanos = nanos
        this.speed = if (speed < MIN_SPEED) 0.0 else speed
        if (course != null) {
            this.course = course
            ready = true
        }
        maxSpeed = this.speed + MAX_GAIN
        east = 0.0
        north = 0.0
        distance = 0.0
        seconds = 0.0
        sincePoint = 0.0
        points.clear()
    }

    /** [along] in m/s², [turn] in rad/s clockwise. */
    fun step(dt: Double, along: Double, turn: Double, still: Boolean) {
        course += turn * dt
        if (expired) return
        seconds += dt
        if (still) {
            speed = 0.0
            return
        }
        // Whatever the slope and calibration leave behind must not creep into the speed.
        val push = if (abs(along) < DEADBAND) 0.0 else along
        speed = (speed + push * dt).coerceIn(0.0, maxSpeed)
        val step = speed * dt
        east += step * sin(course)
        north += step * cos(course)
        distance += step
        sincePoint += step
        if (sincePoint >= POINT_SPACING) {
            points += GapPoint(east, north, millis, speed.toFloat())
            sincePoint = 0.0
        }
    }

    fun reset() {
        ready = false
        restart(0, 0.0, null)
    }

    private companion object {
        const val DEADBAND = 0.12 // m/s²
        const val MAX_GAIN = 15.0 // m/s above the last GPS speed
        const val POINT_SPACING = 10.0 // metres
    }
}

/**
 * Tells standing from moving by vibration, learnt from this vehicle and this mount while GPS is available.
 * An idling engine shakes the phone too, so no fixed level would do.
 */
class StillnessDetector {
    private var x = 0.0
    private var y = 0.0
    private var z = 0.0
    private var variance = 0.0
    private var moving = 0.0
    private var standing = 0.0
    private var quietFor = 0.0
    private var stoppedFor = 0.0 // s, by GPS

    val still get() = quietFor >= HOLD

    /** Root-mean-square shaking over about a second, m/s². */
    val level get() = sqrt(variance)

    /** [speed] is the GPS speed, or null without a fix. */
    fun add(ax: Float, ay: Float, az: Float, dt: Double, speed: Float?) {
        val a = (dt / WINDOW).coerceAtMost(1.0)
        x += a * (ax - x)
        y += a * (ay - y)
        z += a * (az - z)
        val dx = ax - x
        val dy = ay - y
        val dz = az - z
        variance += a * (dx * dx + dy * dy + dz * dz - variance)
        val learn = dt / LEARN
        if (speed != null) {
            if (speed > 5f) moving += (if (moving == 0.0) 1.0 else learn) * (level - moving)
            stoppedFor = if (speed < MIN_SPEED) stoppedFor + dt else 0.0
            // The last of the ride still echoes in the level just after stopping.
            if (stoppedFor > SETTLE) standing += (if (standing == 0.0) 1.0 else learn) * (level - standing)
        }
        val limit = when {
            moving > 2 * standing && standing > 0 -> sqrt(moving * standing)
            else -> SILENT
        }
        quietFor = if (level < limit) quietFor + dt else 0.0
    }

    private companion object {
        const val WINDOW = 1.0 // s
        const val LEARN = 20.0 // s
        const val HOLD = 2.0 // s
        const val SETTLE = 3.0 // s
        const val SILENT = 0.05 // m/s²; a phone on a table
    }
}

/** Brings an angle into -PI..PI. */
fun wrapAngle(radians: Double): Double {
    val turn = 2 * PI
    return radians - turn * Math.floor((radians + PI) / turn)
}
