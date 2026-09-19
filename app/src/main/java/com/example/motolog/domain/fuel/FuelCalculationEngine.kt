package com.example.motolog.domain.fuel

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.model.FuelGrade
import kotlin.math.abs

data class OctaneStat(
    val fuelGrade: String,
    val averageKmL: Double,
    val averageCostPerKm: Double,
    val sampleCount: Int
)

data class FuelStatsSummary(
    val totalDistanceKm: Double,
    val totalFuelLiters: Double,
    val totalCost: Double,
    val runningAverageKmL: Double,
    val runningAverageL100km: Double,
    val runningAverageCostPerKm: Double,
    val bestKmL: Double,
    val worstKmL: Double,
    val octaneStats: List<OctaneStat>,
    val anomalousEntries: Set<Long> // Entry IDs with consumption spikes > 25% (Set: O(1) contains)
)

object FuelCalculationEngine {

    /**
     * Compute trip distance or odometer reading depending on mode toggle
     */
    fun computePair(
        previousOdo: Double,
        inputOdo: Double?,
        inputTrip: Double?,
        isOdometerMode: Boolean
    ): Pair<Double, Double> {
        return if (isOdometerMode) {
            val odo = inputOdo ?: previousOdo
            val trip = OdometerRolloverHandler.calculateDelta(odo, previousOdo)
            Pair(odo, trip)
        } else {
            val trip = inputTrip ?: 0.0
            val odo = previousOdo + trip
            Pair(odo, trip)
        }
    }

    /**
     * Performs a full-to-full calculation across a list of entries ordered by odometer/timestamp.
     * Returns an updated list of entities with retroactively calculated fuelEconomyKmL and costPerKm.
     */
    fun recalculateEntries(entries: List<FuelEntryEntity>): List<FuelEntryEntity> {
        // Chronology first, odometer as tiebreak: after an odometer rollover
        // (999999 -> 120) odometer ordering scrambles the full-to-full pairing.
        val sorted = entries.sortedWith(compareBy<FuelEntryEntity> { it.timestamp }.thenBy { it.odometerKm })
        val result = mutableListOf<FuelEntryEntity>()

        var lastFullTankOdo: Double? = null
        var accumulatedVolume = 0.0
        var accumulatedCost = 0.0

        for (i in sorted.indices) {
            val current = sorted[i]

            if (current.isMissedFillUp) {
                // Missed fill-up: Reset baseline calculation without skewing running averages.
                lastFullTankOdo = if (current.isFullTank) current.odometerKm else null
                accumulatedVolume = 0.0
                accumulatedCost = 0.0
                result.add(
                    current.copy(
                        fuelEconomyKmL = 0.0,
                        costPerKm = if (current.tripDistanceKm > 0) current.totalPricePaid / current.tripDistanceKm else 0.0
                    )
                )
                continue
            }

            if (current.isFullTank) {
                val economy: Double
                val costKm: Double

                if (lastFullTankOdo != null) {
                    val totalVol = accumulatedVolume + current.fuelVolumeLiters
                    val totalCost = accumulatedCost + current.totalPricePaid
                    val distance = OdometerRolloverHandler.calculateDelta(
                        current.odometerKm,
                        lastFullTankOdo,
                        if (accumulatedVolume == 0.0 && current.tripDistanceKm > 0) current.tripDistanceKm else null
                    )

                    if (distance > 0.0 && totalVol > 0.0) {
                        economy = distance / totalVol
                        costKm = totalCost / distance
                    } else {
                        economy = 0.0
                        costKm = 0.0
                    }
                } else {
                    // First full tank in history establishes the baseline
                    economy = 0.0
                    costKm = if (current.tripDistanceKm > 0) current.totalPricePaid / current.tripDistanceKm else 0.0
                }

                lastFullTankOdo = current.odometerKm
                accumulatedVolume = 0.0
                accumulatedCost = 0.0

                result.add(current.copy(fuelEconomyKmL = economy, costPerKm = costKm))
            } else {
                // Partial fill: cannot calculate consumption yet; accumulate volume & cost towards next full tank
                accumulatedVolume += current.fuelVolumeLiters
                accumulatedCost += current.totalPricePaid
                val costKm = if (current.tripDistanceKm > 0) current.totalPricePaid / current.tripDistanceKm else 0.0
                result.add(current.copy(fuelEconomyKmL = 0.0, costPerKm = costKm))
            }
        }

        return result
    }

    /**
     * Compute running stats, averages, octane stats, and anomaly spikes (> 25% deviation from running average)
     */
    fun computeStats(entries: List<FuelEntryEntity>): FuelStatsSummary {
        val validEconomies = entries.filter { it.fuelEconomyKmL > 0.0 }
        val avgKmL = if (validEconomies.isNotEmpty()) {
            validEconomies.map { it.fuelEconomyKmL }.average()
        } else 0.0

        val avgL100km = if (avgKmL > 0.0) 100.0 / avgKmL else 0.0

        val totalCost = entries.sumOf { it.totalPricePaid }
        val totalFuel = entries.sumOf { it.fuelVolumeLiters }
        val totalDistance = entries.sumOf { it.tripDistanceKm }
        val avgCostPerKm = if (totalDistance > 0.0) totalCost / totalDistance else 0.0

        val bestKmL = validEconomies.maxOfOrNull { it.fuelEconomyKmL } ?: 0.0
        val worstKmL = validEconomies.minOfOrNull { it.fuelEconomyKmL } ?: 0.0

        // Detect anomalous spikes: deviation > 25% from running average
        val anomalies = mutableSetOf<Long>()
        if (avgKmL > 0.0) {
            for (e in validEconomies) {
                val deviation = abs(e.fuelEconomyKmL - avgKmL) / avgKmL
                if (deviation >= 0.25) {
                    anomalies.add(e.id)
                }
            }
        }

        // Octane rating analytics: efficiency & cost-per-km per fuel grade
        val octaneStats = entries.groupBy { it.fuelGrade }
            .map { (grade, gradeEntries) ->
                val validGrade = gradeEntries.filter { it.fuelEconomyKmL > 0.0 }
                val gradeAvgKmL = if (validGrade.isNotEmpty()) validGrade.map { it.fuelEconomyKmL }.average() else 0.0
                val gradeCostKm = if (gradeEntries.sumOf { it.tripDistanceKm } > 0.0) {
                    gradeEntries.sumOf { it.totalPricePaid } / gradeEntries.sumOf { it.tripDistanceKm }
                } else 0.0

                OctaneStat(
                    fuelGrade = grade,
                    averageKmL = gradeAvgKmL,
                    averageCostPerKm = gradeCostKm,
                    sampleCount = gradeEntries.size
                )
            }

        return FuelStatsSummary(
            totalDistanceKm = totalDistance,
            totalFuelLiters = totalFuel,
            totalCost = totalCost,
            runningAverageKmL = avgKmL,
            runningAverageL100km = avgL100km,
            runningAverageCostPerKm = avgCostPerKm,
            bestKmL = bestKmL,
            worstKmL = worstKmL,
            octaneStats = octaneStats,
            anomalousEntries = anomalies
        )
    }
}
