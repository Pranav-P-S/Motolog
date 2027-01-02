package com.example.speedometer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

const val GRAVITY = 9.80665f

/**
 * Where the phone sits during a ride. Controls IMU filtering strength and
 * braking/acceleration thresholds so pocket bounce does not look like hard braking.
 */
enum class MountMode(
    val label: Int,
    val icon: Int,
    val emaAlpha: Float,
    val imuWeight: Float,
    val brakeThresholdG: Float,
    val accelThresholdG: Float,
    val maxValidG: Float,
    val reckonSeconds: Double // how long an estimate without GPS is believed
) {
    MOUNT(
        label = R.string.mount_rigid,
        icon = R.drawable.ic_mount,
        emaAlpha = 0.35f,
        imuWeight = 0.65f,
        brakeThresholdG = 0.12f,
        accelThresholdG = 0.10f,
        maxValidG = 2.5f,
        reckonSeconds = 180.0
    ),
    POCKET(
        label = R.string.mount_pocket,
        icon = R.drawable.ic_pocket,
        emaAlpha = 0.12f,
        imuWeight = 0.35f,
        brakeThresholdG = 0.22f,
        accelThresholdG = 0.18f,
        maxValidG = 1.8f,
        reckonSeconds = 60.0
    )
}

/**
 * Pure-Kotlin filter that fuses GPS speed changes with world-frame horizontal
 * acceleration from the IMU (already rotated out of the phone frame).
 */
class SensorFusionFilter(var mode: MountMode = MountMode.MOUNT) {
    var longG = 0f
        private set
    var latG = 0f
        private set

    private var smoothedLongG = 0f
    private var smoothedLatG = 0f
    private var initialized = false

    fun reset() {
        smoothedLongG = 0f
        smoothedLatG = 0f
        longG = 0f
        latG = 0f
        initialized = false
    }

    /**
     * Updates [longG] (positive = accelerating, negative = braking) and [latG].
     * When IMU values are null, falls back cleanly to GPS-derived [gpsAccelG].
     */
    fun update(
        gpsAccelG: Float,
        bearingRad: Float?,
        worldAxEast: Float?,
        worldAyNorth: Float?
    ) {
        val cfg = mode
        val clampedGps = gpsAccelG.coerceIn(-cfg.maxValidG, cfg.maxValidG)

        val rawLong: Float
        val rawLat: Float
        if (worldAxEast != null && worldAyNorth != null && bearingRad != null) {
            val sinB = sin(bearingRad)
            val cosB = cos(bearingRad)
            val imuLong = (worldAxEast * sinB + worldAyNorth * cosB) / GRAVITY
            val imuLat = (worldAxEast * cosB - worldAyNorth * sinB) / GRAVITY
            val clampedImuLong = imuLong.coerceIn(-cfg.maxValidG, cfg.maxValidG)
            val clampedImuLat = imuLat.coerceIn(-cfg.maxValidG, cfg.maxValidG)
            rawLong = cfg.imuWeight * clampedImuLong + (1f - cfg.imuWeight) * clampedGps
            rawLat = clampedImuLat
        } else {
            rawLong = clampedGps
            rawLat = 0f
        }

        if (!initialized) {
            smoothedLongG = rawLong
            smoothedLatG = rawLat
            initialized = true
        } else {
            val a = cfg.emaAlpha
            smoothedLongG = a * rawLong + (1f - a) * smoothedLongG
            smoothedLatG = a * rawLat + (1f - a) * smoothedLatG
        }

        // Suppress tiny sensor noise around zero so standing/cruising reads clean.
        longG = if (abs(smoothedLongG) < 0.02f) 0f else smoothedLongG
        latG = if (abs(smoothedLatG) < 0.02f) 0f else smoothedLatG
    }

    val isBraking get() = longG <= -mode.brakeThresholdG
    val isAccelerating get() = longG >= mode.accelThresholdG
}

/**
 * Aggregated motion stats stored alongside a high-detail trip.
 */
data class TripStats(
    val highDetail: Boolean = true,
    val mountMode: MountMode = MountMode.MOUNT,
    val brakeMs: Long = 0L,
    val accelMs: Long = 0L,
    val brakeCount: Int = 0,
    val longestBrakeDist: Double = 0.0,
    val maxAccelG: Float = 0f,
    val maxBrakeG: Float = 0f,
    val maxLatG: Float = 0f
) {
    fun brakePercent(durationMs: Long): Int =
        if (durationMs <= 0) 0 else ((brakeMs * 100.0) / durationMs).toInt().coerceIn(0, 100)

    fun accelPercent(durationMs: Long): Int =
        if (durationMs <= 0) 0 else ((accelMs * 100.0) / durationMs).toInt().coerceIn(0, 100)

    fun toLowData(): TripStats = TripStats(
        highDetail = false,
        mountMode = mountMode
    )
}
