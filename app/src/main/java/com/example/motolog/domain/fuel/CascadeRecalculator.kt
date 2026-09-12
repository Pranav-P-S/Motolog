package com.example.motolog.domain.fuel

import com.example.motolog.data.db.FuelEntryDao
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.VehicleDao

class CascadeRecalculator(
    private val fuelEntryDao: FuelEntryDao,
    private val vehicleDao: VehicleDao
) {
    /**
     * Retroactively recalculates trip deltas, fuel economy, and running averages
     * for all entries of a given vehicle, and persists changes.
     */
    suspend fun recalculateForVehicle(vehicleId: Long): List<FuelEntryEntity> {
        val entries = fuelEntryDao.getFuelEntriesForVehicleSync(vehicleId)
        if (entries.isEmpty()) {
            return emptyList()
        }

        val recalculated = FuelCalculationEngine.recalculateEntries(entries)
        fuelEntryDao.insertEntries(recalculated)

        // Update vehicle's current odometer with the latest entry's odometer
        val latestOdo = recalculated.maxOfOrNull { it.odometerKm } ?: 0.0
        val vehicle = vehicleDao.getVehicleById(vehicleId)
        if (vehicle != null && latestOdo > vehicle.currentOdometerKm) {
            vehicleDao.updateVehicle(
                vehicle.copy(
                    currentOdometerKm = latestOdo,
                    lastUpdatedTimestamp = System.currentTimeMillis()
                )
            )
        }

        return recalculated
    }
}
