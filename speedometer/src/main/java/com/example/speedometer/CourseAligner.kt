package com.example.speedometer

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Learns which way the motion sensors' horizontal frame points, from GPS alone.
 *
 * Android's gyroscope attitude removes the phone's tilt but has no idea where north is, and the compass is
 * useless beside an engine. Yet both GPS and the accelerometer see every change of velocity, so the angle that
 * best turns one set of changes into the other is the missing heading. How the phone lies never enters into it.
 */
class CourseAligner {
    // Sum of (GPS change) * conjugate(sensor change), taking east as real and north as imaginary.
    private var re = 0.0
    private var im = 0.0
    private var gpsEnergy = 0.0
    private var sensorEnergy = 0.0
    private var sinceConfident = Double.MAX_VALUE

    /** Angle from the sensor frame to east-north, in radians. Meaningful only while [aligned]. */
    var offset = 0.0
        private set

    val aligned get() = sinceConfident < KEEP

    /** How well the two sets of changes agree, 0 to 1. */
    val agreement get() = hypot(re, im) / sqrt(gpsEnergy * sensorEnergy).coerceAtLeast(1e-9)

    /** Velocity changes over the same [seconds], in m/s. */
    fun observe(gpsEast: Double, gpsNorth: Double, sensorX: Double, sensorY: Double, seconds: Double) {
        sinceConfident += seconds
        val fade = exp(-seconds / MEMORY)
        re *= fade
        im *= fade
        gpsEnergy *= fade
        sensorEnergy *= fade
        // A steady cruise holds only noise, which would drown the turns and braking that matter.
        if (maxOf(hypot(gpsEast, gpsNorth), hypot(sensorX, sensorY)) < MIN_CHANGE) return
        re += gpsEast * sensorX + gpsNorth * sensorY
        im += gpsNorth * sensorX - gpsEast * sensorY
        gpsEnergy += gpsEast * gpsEast + gpsNorth * gpsNorth
        sensorEnergy += sensorX * sensorX + sensorY * sensorY
        if (gpsEnergy >= MIN_ENERGY && agreement >= MIN_AGREEMENT) {
            offset = atan2(im, re)
            sinceConfident = 0.0
        }
    }

    fun reset() {
        re = 0.0
        im = 0.0
        gpsEnergy = 0.0
        sensorEnergy = 0.0
        sinceConfident = Double.MAX_VALUE
    }

    private companion object {
        const val MEMORY = 120.0 // s; long enough for several junctions, short enough to follow gyroscope drift
        const val KEEP = 300.0 // s an answer outlives the evidence for it, as on a long straight
        const val MIN_CHANGE = 0.6 // m/s
        const val MIN_ENERGY = 12.0 // (m/s)^2, about two firm accelerations
        const val MIN_AGREEMENT = 0.7
    }
}
