package com.example.motolog.domain.units

import com.example.motolog.data.model.ConsumptionUnit
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.PressureUnit
import com.example.motolog.data.model.VolumeUnit

object UnitConverter {
    const val KM_TO_MILES = 0.621371192
    const val MILES_TO_KM = 1.609344
    const val LITERS_TO_US_GAL = 0.264172052
    const val US_GAL_TO_LITERS = 3.785411784
    const val LITERS_TO_UK_GAL = 0.219969248
    const val UK_GAL_TO_LITERS = 4.54609
    const val PSI_TO_BAR = 0.0689475729
    const val BAR_TO_PSI = 14.5037738

    fun convertDistance(km: Double, targetUnit: DistanceUnit): Double {
        return when (targetUnit) {
            DistanceUnit.KILOMETERS -> km
            DistanceUnit.MILES -> km * KM_TO_MILES
        }
    }

    fun distanceToKm(value: Double, sourceUnit: DistanceUnit): Double {
        return when (sourceUnit) {
            DistanceUnit.KILOMETERS -> value
            DistanceUnit.MILES -> value * MILES_TO_KM
        }
    }

    fun convertVolume(liters: Double, targetUnit: VolumeUnit): Double {
        return when (targetUnit) {
            VolumeUnit.LITERS -> liters
            VolumeUnit.US_GALLONS -> liters * LITERS_TO_US_GAL
            VolumeUnit.UK_GALLONS -> liters * LITERS_TO_UK_GAL
        }
    }

    fun volumeToLiters(value: Double, sourceUnit: VolumeUnit): Double {
        return when (sourceUnit) {
            VolumeUnit.LITERS -> value
            VolumeUnit.US_GALLONS -> value * US_GAL_TO_LITERS
            VolumeUnit.UK_GALLONS -> value * UK_GAL_TO_LITERS
        }
    }

    /**
     * Converts baseline km/L to the target consumption display unit:
     * - km/L: km / L
     * - L/100km: 100 / (km/L)
     * - US MPG: (km * 0.621371) / (L * 0.264172) = km/L * 2.35214583
     * - UK MPG: (km * 0.621371) / (L * 0.219969) = km/L * 2.82480936
     */
    fun calculateEconomy(kmPerLiter: Double, unit: ConsumptionUnit): Pair<Double, String> {
        if (kmPerLiter <= 0.0) return Pair(0.0, "-")

        return when (unit) {
            ConsumptionUnit.KM_PER_LITER -> Pair(kmPerLiter, "km/L")
            ConsumptionUnit.L_PER_100KM -> Pair(100.0 / kmPerLiter, "L/100km")
            ConsumptionUnit.US_MPG -> Pair(kmPerLiter * 2.35214583, "US MPG")
            ConsumptionUnit.UK_MPG -> Pair(kmPerLiter * 2.82480936, "UK MPG")
        }
    }

    /**
     * Consumption display inferred from the paired distance/volume units.
     * Used when no explicit consumption preference is set.
     */
    fun calculateEconomy(kmPerLiter: Double, distanceUnit: DistanceUnit, volumeUnit: VolumeUnit): Pair<Double, String> {
        return when {
            distanceUnit == DistanceUnit.MILES && volumeUnit == VolumeUnit.US_GALLONS ->
                calculateEconomy(kmPerLiter, ConsumptionUnit.US_MPG)
            distanceUnit == DistanceUnit.MILES && volumeUnit == VolumeUnit.UK_GALLONS ->
                calculateEconomy(kmPerLiter, ConsumptionUnit.UK_MPG)
            else -> calculateEconomy(kmPerLiter, ConsumptionUnit.KM_PER_LITER)
        }
    }

    fun convertPressure(psi: Double, targetUnit: PressureUnit): Double {
        return when (targetUnit) {
            PressureUnit.PSI -> psi
            PressureUnit.BAR -> psi * PSI_TO_BAR
        }
    }

    fun pressureToPsi(value: Double, sourceUnit: PressureUnit): Double {
        return when (sourceUnit) {
            PressureUnit.PSI -> value
            PressureUnit.BAR -> value * BAR_TO_PSI
        }
    }
}
