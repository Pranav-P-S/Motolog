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

        // Update vehicle's current odometer with the LATEST entry's cluster
        // reading (maxOf would freeze it at the pre-rollover value forever
        // after an odometer wrap).
        val latest = recalculated.maxByOrNull { it.timestamp }
        val latestOdo = latest?.odometerKm
        val vehicle = vehicleDao.getVehicleById(vehicleId)
        if (vehicle != null && latestOdo != null && latestOdo != vehicle.currentOdometerKm) {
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
