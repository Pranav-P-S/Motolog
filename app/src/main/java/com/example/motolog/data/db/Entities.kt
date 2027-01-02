package com.example.motolog.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val make: String,
    val model: String,
    val year: Int,
    val tankCapacityLiters: Double,
    val usableReserveVolumeLiters: Double,
    val frontTyrePressurePsi: Double = 36.0,
    val rearTyrePressurePsi: Double = 42.0,
    val currentOdometerKm: Double = 0.0,
    val lastUpdatedTimestamp: Long = System.currentTimeMillis(),
    val manualPdfPath: String? = null,
    val isStorageMode: Boolean = false,
    val storagePrepChecklistJson: String = "{\"fuelStabilizer\":false,\"batteryTender\":false,\"tyreOverinflation\":false}"
)

@Entity(
    tableName = "fuel_entries",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId"), Index("timestamp")]
)
data class FuelEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val odometerKm: Double,
    val tripDistanceKm: Double,
    val fuelVolumeLiters: Double,
    val totalPricePaid: Double,
    val pricePerLiter: Double,
    val isFullTank: Boolean = true,
    val isMissedFillUp: Boolean = false,
    val fuelGrade: String = "RON_95",
    val fuelEconomyKmL: Double = 0.0,
    val costPerKm: Double = 0.0,
    val stationName: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val receiptImagePath: String? = null,
    val notes: String? = null
)

@Entity(
    tableName = "maintenance_tasks",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId")]
)
data class MaintenanceTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val title: String,
    val intervalKm: Double = 5000.0,
    val intervalMonths: Int = 6,
    val lastPerformedOdometerKm: Double = 0.0,
    val lastPerformedTimestamp: Long = System.currentTimeMillis(),
    val partNumber: String? = null,
    val shopNotes: String? = null,
    val isCustom: Boolean = false
)

@Entity(
    tableName = "tco_expenses",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId"), Index("timestamp")]
)
data class TcoExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val category: String,
    val amount: Double,
    val notes: String? = null
)

@Entity(
    tableName = "tyre_pressure_logs",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId"), Index("timestamp")]
)
data class TyrePressureLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val odometerKm: Double,
    val frontPressurePsi: Double,
    val rearPressurePsi: Double,
    val notes: String? = null
)

@Entity(
    tableName = "service_logs",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MaintenanceTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId"), Index("taskId"), Index("timestamp")]
)
data class ServiceLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val taskId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val odometerKm: Double,
    val cost: Double = 0.0,
    val notes: String? = null
)

/**
 * A paper that runs out, such as insurance. Dates are whole days since 1970-01-01,
 * so a change of time zone never moves an expiry.
 */
@Entity(
    tableName = "vehicle_documents",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId")]
)
data class VehicleDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val type: String,
    val expiryEpochDay: Long,
    val number: String? = null,
    /** The last reminder shown for this expiry date, as a [com.example.motolog.domain.documents.ReminderStage] level. */
    val remindedLevel: Int = 0
)
