package com.example.motolog.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.motolog.data.model.ConsumptionUnit
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.PressureUnit
import com.example.motolog.data.model.VolumeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppPreferences(
    val launchScreenOverride: String = "DEFAULT", // "DEFAULT", "FUEL", "MAINTENANCE"
    val themeMode: String = "AMOLED", // "LIGHT", "DARK", "AMOLED", "SYSTEM"
    val dynamicColor: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val currencySymbol: String = "$",
    val distanceUnit: DistanceUnit = DistanceUnit.KILOMETERS,
    val volumeUnit: VolumeUnit = VolumeUnit.LITERS,
    val consumptionUnit: ConsumptionUnit = ConsumptionUnit.KM_PER_LITER,
    val pressureUnit: PressureUnit = PressureUnit.PSI,
    val is24HourFormat: Boolean = true,
    val dateFormatPattern: String = "dd-MM-yyyy"
)

class PreferencesRepository(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("motolog_prefs", Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    private fun loadPreferences(): AppPreferences {
        return AppPreferences(
            launchScreenOverride = prefs.getString("launch_override", "DEFAULT") ?: "DEFAULT",
            themeMode = prefs.getString("theme_mode", "AMOLED") ?: "AMOLED",
            dynamicColor = prefs.getBoolean("dynamic_color", true),
            hapticsEnabled = prefs.getBoolean("haptics_enabled", true),
            biometricLockEnabled = prefs.getBoolean("biometric_lock", false),
            currencySymbol = prefs.getString("currency_symbol", "$") ?: "$",
            distanceUnit = DistanceUnit.fromString(prefs.getString("distance_unit", "KILOMETERS") ?: "KILOMETERS"),
            volumeUnit = VolumeUnit.fromString(prefs.getString("volume_unit", "LITERS") ?: "LITERS"),
            consumptionUnit = ConsumptionUnit.fromString(prefs.getString("consumption_unit", "KM_PER_LITER") ?: "KM_PER_LITER"),
            pressureUnit = PressureUnit.fromString(prefs.getString("pressure_unit", "PSI") ?: "PSI"),
            is24HourFormat = prefs.getBoolean("is_24_hour", true),
            dateFormatPattern = prefs.getString("date_format", "dd-MM-yyyy") ?: "dd-MM-yyyy"
        )
    }

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(_preferences.value)
        prefs.edit()
            .putString("launch_override", updated.launchScreenOverride)
            .putString("theme_mode", updated.themeMode)
            .putBoolean("dynamic_color", updated.dynamicColor)
            .putBoolean("haptics_enabled", updated.hapticsEnabled)
            .putBoolean("biometric_lock", updated.biometricLockEnabled)
            .putString("currency_symbol", updated.currencySymbol)
            .putString("distance_unit", updated.distanceUnit.name)
            .putString("volume_unit", updated.volumeUnit.name)
            .putString("consumption_unit", updated.consumptionUnit.name)
            .putString("pressure_unit", updated.pressureUnit.name)
            .putBoolean("is_24_hour", updated.is24HourFormat)
            .putString("date_format", updated.dateFormatPattern)
            .apply()
        _preferences.value = updated
    }
}
