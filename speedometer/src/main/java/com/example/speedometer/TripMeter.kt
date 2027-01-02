package com.example.speedometer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Below this (m/s) a GPS speed is indistinguishable from standing still. */
const val MIN_SPEED = 0.5f

const val MAX_ACCURACY = 50f // metres; worse fixes are ignored
private const val MAX_SPEED = 140.0 // m/s (~500 km/h); a bigger jump is a bad fix
private const val MAX_REJECTED = 5 // in a row; beyond this the anchor itself must be the bad fix

/** Turns GPS fixes (and optional IMU acceleration) into distance, top speed, braking/G stats, and a route. */
class TripMeter(mountMode: MountMode = MountMode.MOUNT) {
    var distance = 0.0 // metres
        private set
    var maxSpeed = 0f // m/s
        private set
    val route = Route(withTelemetry = true)

    private val fusion = SensorFusionFilter(mountMode)
    var mountMode: MountMode
        get() = fusion.mode
        set(value) {
            fusion.mode = value
        }

    var brakeMs = 0L
        private set
    var accelMs = 0L
        private set
    var brakeCount = 0
        private set
    var longestBrakeDist = 0.0
        private set
    var maxAccelG = 0f
        private set
    var maxBrakeG = 0f
        private set
    var maxLatG = 0f
        private set

    private var anchored = false
    private var lat = 0.0
    private var lon = 0.0
    private var time = 0L
    private var prevSpeed = 0f
    private var recordedMs = 0L
    private var sincePoint = 0.0
    private var rejected = 0
    private var braking = false
    private var currentBrakeDist = 0.0

    fun stats(): TripStats = TripStats(
        highDetail = true,
        mountMode = fusion.mode,
        brakeMs = brakeMs,
        accelMs = accelMs,
        brakeCount = brakeCount,
        longestBrakeDist = longestBrakeDist,
        maxAccelG = maxAccelG,
        maxBrakeG = maxBrakeG,
        maxLatG = maxLatG
    )

    fun add(
        lat: Double,
        lon: Double,
        speed: Float,
        accuracy: Float,
        nanos: Long,
        bearingRad: Float? = null,
        worldAxEast: Float? = null,
        worldAyNorth: Float? = null,
        gap: Gap? = null
    ) {
        if (accuracy > MAX_ACCURACY) return
        var dtMs = 0L
        var stepMetres = 0.0
        var gpsAccelG = 0f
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
                prevSpeed = 0f
                endBrakeEvent()
                return
            }
            dtMs = ((nanos - time) / 1_000_000L).coerceAtLeast(0L)
            stepMetres = bridge(gap, lat, lon) ?: metres
            distance += stepMetres
            sincePoint += stepMetres
            recordedMs += dtMs
            gpsAccelG = ((speed - prevSpeed) / seconds / GRAVITY).toFloat()
            fusion.update(gpsAccelG, bearingRad, worldAxEast, worldAyNorth)
            recordMotion(dtMs, stepMetres)
        } else {
            fusion.reset()
            endBrakeEvent()
        }
        this.lat = lat
        this.lon = lon
        time = nanos
        prevSpeed = speed
        if (speed > maxSpeed) maxSpeed = speed
        if (!anchored || sincePoint >= route.spacing) addPoint(speed)
        anchored = true
        rejected = 0
    }

    /** Follows an estimated path to the new fix instead of cutting straight across. Returns its length, or null. */
    private fun bridge(gap: Gap?, toLat: Double, toLon: Double): Double? {
        if (gap == null || gap.startNanos != time) return null
        val fitted = gap.fitTo(
            east = Math.toRadians(toLon - lon) * EARTH_RADIUS * cos(Math.toRadians(lat)),
            north = Math.toRadians(toLat - lat) * EARTH_RADIUS
        ) ?: return null
        addPath(fitted.points.dropLast(1)) // the fix itself is the last point
        return fitted.length
    }

    /** Draws estimated points, counted from the anchor. Totals are left to the caller. */
    private fun addPath(points: List<GapPoint>) {
        var metres = 0.0
        var east = 0.0
        var north = 0.0
        for (p in points) {
            metres += hypot(p.east - east, p.north - north)
            east = p.east
            north = p.north
            val at = offset(lat, lon, east, north)
            route.add(
                x = mercatorX(at.lon), y = mercatorY(at.lat), speed = p.speed,
                elapsedMs = recordedMs + p.millis, distanceM = distance + metres
            )
        }
    }

    private fun recordMotion(dtMs: Long, stepMetres: Double) {
        val lg = fusion.longG
        val latAbs = abs(fusion.latG)
        if (lg > maxAccelG) maxAccelG = lg
        if (-lg > maxBrakeG) maxBrakeG = -lg
        if (latAbs > maxLatG) maxLatG = latAbs

        if (fusion.isBraking) {
            brakeMs += dtMs
            if (!braking) {
                braking = true
                brakeCount++
                currentBrakeDist = 0.0
            }
            currentBrakeDist += stepMetres
            if (currentBrakeDist > longestBrakeDist) longestBrakeDist = currentBrakeDist
        } else {
            endBrakeEvent()
            if (fusion.isAccelerating) accelMs += dtMs
        }
    }

    private fun endBrakeEvent() {
        braking = false
        currentBrakeDist = 0.0
    }

    /**
     * Ends the current stretch: movement until the next [add] is not counted. A [gap] that no fix has closed
     * is kept as estimated, as when the ride ends in an underground car park.
     */
    fun pause(gap: Gap? = null) {
        if (anchored && sincePoint > 0) addPoint(prevSpeed)
        if (anchored && gap != null && gap.startNanos == time) {
            addPath(gap.points)
            distance += gap.length
            recordedMs += gap.points.last().millis
        }
        anchored = false
        endBrakeEvent()
        fusion.reset()
    }

    private fun addPoint(speed: Float) {
        route.add(
            x = mercatorX(lon),
            y = mercatorY(lat),
            speed = speed,
            elapsedMs = recordedMs,
            longG = fusion.longG,
            latG = fusion.latG,
            distanceM = distance
        )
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
    return 2 * EARTH_RADIUS * asin(sqrt(a.coerceAtMost(1.0)))
}

private const val EARTH_RADIUS = 6_371_008.8 // metres

/** The place some metres east and north of another. For distances where the Earth is flat. */
fun offset(lat: Double, lon: Double, east: Double, north: Double) = GeoPoint(
    lat + Math.toDegrees(north / EARTH_RADIUS),
    lon + Math.toDegrees(east / (EARTH_RADIUS * cos(Math.toRadians(lat))))
)
