package com.example.motolog.domain.tco

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.domain.fuel.FuelCalculationEngine

/** One vehicle's figures, on the same basis as its own fuel and cost screens. 0 means not known yet. */
data class VehicleFigures(
    val vehicle: VehicleEntity,
    val distanceKm: Double,
    val averageKmL: Double,
    val totalCost: Double,
    val costPerKm: Double
)

object VehicleComparison {
    fun of(
        vehicles: List<VehicleEntity>,
        fuelEntries: List<FuelEntryEntity>,
        expenses: List<TcoExpenseEntity>
    ): List<VehicleFigures> {
        val fuelByVehicle = fuelEntries.groupBy { it.vehicleId }
        val expensesByVehicle = expenses.groupBy { it.vehicleId }
        return vehicles.map { vehicle ->
            val fuel = fuelByVehicle[vehicle.id].orEmpty()
            val stats = FuelCalculationEngine.computeStats(fuel)
            val tco = TcoCalculator.calculateTco(fuel, expensesByVehicle[vehicle.id].orEmpty(), stats.totalDistanceKm)
            VehicleFigures(vehicle, stats.totalDistanceKm, stats.runningAverageKmL, tco.grandTotalCost, tco.trueCostPerKm)
        }.sortedBy { it.vehicle.id }
    }
}
