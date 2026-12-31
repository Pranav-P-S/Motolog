package com.example.speedometer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Samples the phone's linear accelerometer and rotation vector while a trip is recording,
 * rotating phone-frame acceleration into the world horizontal frame (east, north).
 * Gracefully degrades to null readings if the device lacks those sensors.
 */
class MotionCollector(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val linearAccel = sensors?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rotation = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    private val rotMatrix = FloatArray(9)
    private var hasRotation = false
    private var running = false

    // Latest smoothed world-frame horizontal acceleration (m/s^2)
    private var sumEast = 0f
    private var sumNorth = 0f
    private var sampleCount = 0

    // Peak magnitude seen since last consume() for preserving short impulses
    var peakMagG = 0f
        private set

    val hasSensors get() = linearAccel != null && rotation != null

    fun start() {
        if (running || sensors == null || linearAccel == null || rotation == null) return
        running = true
        hasRotation = false
        resetWindow()
        sensors.registerListener(this, rotation, SensorManager.SENSOR_DELAY_GAME)
        sensors.registerListener(this, linearAccel, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!running) return
        running = false
        sensors?.unregisterListener(this)
        resetWindow()
    }

    /** Returns averaged world (east, north) acceleration in m/s^2 since the last call, or null. */
    fun consumeHorizontalAccel(): Pair<Float, Float>? {
        if (sampleCount == 0) return null
        val east = sumEast / sampleCount
        val north = sumNorth / sampleCount
        resetWindow()
        return east to north
    }

    private fun resetWindow() {
        sumEast = 0f
        sumNorth = 0f
        sampleCount = 0
        peakMagG = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                hasRotation = true
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!hasRotation) return
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                // Row-major 3x3 rotation matrix: phone -> world (X=east, Y=north, Z=up)
                val east = rotMatrix[0] * ax + rotMatrix[1] * ay + rotMatrix[2] * az
                val north = rotMatrix[3] * ax + rotMatrix[4] * ay + rotMatrix[5] * az
                sumEast += east
                sumNorth += north
                sampleCount++
                val magG = kotlin.math.sqrt(east * east + north * north) / GRAVITY
                if (magG > peakMagG) peakMagG = magG
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
