package com.example.speedometer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock.elapsedRealtimeNanos
import kotlin.math.abs

/**
 * Feeds the phone's motion sensors to [fusion] while a trip is recording, levelled by the phone's attitude so
 * that it may lie any way up. Without the sensors everything falls back to GPS alone.
 */
class MotionCollector(context: Context, private val hasFix: () -> Boolean) : SensorEventListener {
    val fusion = MotionFusion()
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val accel = sensors?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gyro = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    // The game vector ignores the compass, which engines and magnetic mounts mislead.
    private val attitude = sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val matrix = FloatArray(9)
    private val level = FloatArray(3)
    private var hasAttitude = false
    private var running = false
    private var clockOffset: Long? = null

    val available get() = accel != null && attitude != null

    /** Dead reckoning needs to feel turns as well. */
    val canReckon get() = available && gyro != null

    fun start() {
        if (running || !available) return
        running = true
        hasAttitude = false
        clockOffset = null
        fusion.reset()
        for (sensor in listOfNotNull(attitude, accel, gyro)) {
            sensors!!.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        if (!running) return
        running = false
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(matrix, v)
                hasAttitude = true
            }
            Sensor.TYPE_GYROSCOPE -> if (hasAttitude) {
                rotate(matrix, v[0], v[1], v[2], level)
                fusion.onTurn(level[2])
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> if (hasAttitude) {
                rotate(matrix, v[0], v[1], v[2], level)
                fusion.onAccel(event.timestamp + offset(event.timestamp), level[0], level[1], level[2], hasFix())
            }
        }
    }

    /** Some phones stamp sensor events with a clock that stops in deep sleep; fixes never do. */
    private fun offset(timestamp: Long): Long = clockOffset ?: run {
        val difference = elapsedRealtimeNanos() - timestamp
        (if (abs(difference) > 1_000_000_000L) difference else 0L).also { clockOffset = it }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
