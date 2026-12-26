package com.example.speedometer

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Below this (m/s) a GPS speed is indistinguishable from standing still. */
const val MIN_SPEED = 0.5f

private const val MAX_ACCURACY = 50f // metres; worse fixes are ignored
private const val MAX_SPEED = 140.0 // m/s (~500 km/h); a bigger jump is a bad fix
private const val MAX_REJECTED = 5 // in a row; beyond this the anchor itself must be the bad fix

/** Turns GPS fixes into distance, top speed and a route. No Android types, so it runs in plain unit tests. */
class TripMeter {
    var distance = 0.0 // metres
        private set
    var maxSpeed = 0f // m/s
        private set
    val route = Route()

    private var anchored = false
    private var lat = 0.0
    private var lon = 0.0
    private var time = 0L
    private var sincePoint = 0.0
    private var rejected = 0

    fun add(lat: Double, lon: Double, speed: Float, accuracy: Float, nanos: Long) {
        if (accuracy > MAX_ACCURACY) return
        if (anchored) {
            val metres = metresBetween(this.lat, this.lon, lat, lon)
            val seconds = (nanos - time) / 1e9
            if (seconds <= 0) return
            if (metres / seconds > MAX_SPEED) {
                if (++rejected == MAX_REJECTED) anchored = false // start afresh from the next fix
                return
            }
            rejected = 0
            // Parked: the position wanders inside the error circle. Hold the anchor so it never adds up,
            // but keep the clock current or the jump check above would weaken the longer we stand.
            if (speed < MIN_SPEED && metres < 3 * accuracy) {
                time = nanos
                return
            }
            distance += metres
            sincePoint += metres
        }
        this.lat = lat
        this.lon = lon
        time = nanos
        if (speed > maxSpeed) maxSpeed = speed
        if (!anchored || sincePoint >= route.spacing) addPoint()
        anchored = true
        rejected = 0
    }

    /** Ends the current stretch: movement until the next [add] is not counted. */
    fun pause() {
        if (anchored && sincePoint > 0) addPoint()
        anchored = false
    }

    private fun addPoint() {
        route.add(mercatorX(lon), mercatorY(lat))
        sincePoint = 0.0
    }
}

/** Web-Mercator world size. 30 bits is under 4 cm per step at the equator. */
const val WORLD = 1 shl 30

fun mercatorX(lon: Double) = ((lon + 180) / 360 * WORLD).toInt()

fun mercatorY(lat: Double): Int {
    val s = sin(Math.toRadians(lat.coerceIn(-85.05, 85.05)))
    return ((0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * WORLD).toInt()
}

fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val a = sin(Math.toRadians(lat2 - lat1) / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(Math.toRadians(lon2 - lon1) / 2).pow(2)
    return 2 * 6_371_008.8 * asin(sqrt(a.coerceAtMost(1.0)))
}
