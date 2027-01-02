package com.example.speedometer

import android.content.Context
import android.content.SharedPreferences
import kotlin.reflect.KProperty

/** The user's settings. */
class Preferences(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Change it with [Tracker.choose], which also switches the odometer. */
    var vehicle by Setting(Vehicle.entries[prefs.getInt("vehicle", 0)]) { putInt("vehicle", it.ordinal) }
    var unit by Setting(SpeedUnit.entries[prefs.getInt("unit", 0)]) { putInt("unit", it.ordinal) }

    /** Speed alert threshold in m/s; 0 is off. */
    var speedLimit by Setting(prefs.getFloat("limit", 0f)) { putFloat("limit", it) }
    var darkMap by Setting(prefs.getBoolean("darkMap", true)) { putBoolean("darkMap", it) }
    var tab by Setting(prefs.getInt("tab", 0)) { putInt("tab", it) }

    /** Keep the screen on even when no trip is recording. */
    var alwaysOn by Setting(prefs.getBoolean("alwaysOn", false)) { putBoolean("alwaysOn", it) }

    /** Stop the trip's clock while standing still. */
    var autoPause by Setting(prefs.getBoolean("autoPause", false)) { putBoolean("autoPause", it) }

    /** Rigid mount vs pocket filtering for IMU/braking/G-force telemetry. */
    var mountMode by Setting(
        MountMode.entries[prefs.getInt("mountMode", 0).coerceIn(0, MountMode.entries.lastIndex)]
    ) { putInt("mountMode", it.ordinal) }

    /** Experimental: estimate speed and position from the motion sensors while GPS is missing. */
    var reckoning by Setting(prefs.getBoolean("reckoning", false)) { putBoolean("reckoning", it) }

    /** Experimental: read the engine speed from its sound. */
    var soundRpm by Setting(prefs.getBoolean("soundRpm", false)) { putBoolean("soundRpm", it) }

    /** What the current vehicle's engine sounds like, or null before calibration. */
    var engine: EngineProfile?
        get() = prefs.getString(engineKey, null)?.let(EngineProfile::decode)
        set(value) = prefs.edit().putString(engineKey, value?.encode()).apply()
    private val engineKey get() = "engine.${vehicle.ordinal}"

    /** A trip was saved since History was last opened. */
    var unseenTrip by Setting(prefs.getBoolean("unseen", false)) { putBoolean("unseen", it) }

    /** Highest speed on the gauge's dial, in [unit]. Remembered per vehicle and unit; 0 restores the default. */
    var gaugeMax: Int
        get() = prefs.getInt(gaugeMaxKey, 0).takeIf { it > 0 } ?: vehicle.defaultGaugeMax(unit)
        set(value) = prefs.edit().putInt(gaugeMaxKey, if (value == 0) 0 else value.coerceIn(GaugeScale.RANGE)).apply()
    private val gaugeMaxKey get() = "gaugeMax.${vehicle.ordinal}.${unit.ordinal}"

    /** A value held in memory and written to [prefs] whenever it changes. */
    private inner class Setting<T>(private var value: T, private val write: SharedPreferences.Editor.(T) -> Unit) {
        operator fun getValue(owner: Any?, property: KProperty<*>) = value
        operator fun setValue(owner: Any?, property: KProperty<*>, new: T) {
            value = new
            prefs.edit().apply { write(new) }.apply()
        }
    }
}
