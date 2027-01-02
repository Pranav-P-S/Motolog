package com.example.motolog.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY lastUpdatedTimestamp DESC")
    fun getAllVehicles(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles ORDER BY lastUpdatedTimestamp DESC")
    suspend fun getAllVehiclesSync(): List<VehicleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    suspend fun getVehicleById(id: Long): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    fun observeVehicleById(id: Long): Flow<VehicleEntity?>

    @Query("SELECT * FROM vehicles ORDER BY lastUpdatedTimestamp DESC LIMIT 1")
    suspend fun getLatestVehicle(): VehicleEntity?

    @Query("SELECT COUNT(*) FROM vehicles")
    suspend fun getVehicleCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehicle(vehicle: VehicleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehicles(vehicles: List<VehicleEntity>)

    @Update
    suspend fun updateVehicle(vehicle: VehicleEntity)

    @Delete
    suspend fun deleteVehicle(vehicle: VehicleEntity)

    @Query("DELETE FROM vehicles")
    suspend fun deleteAllVehicles()
}

@Dao
interface FuelEntryDao {
    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId ORDER BY timestamp ASC, odometerKm ASC")
    fun getFuelEntriesForVehicle(vehicleId: Long): Flow<List<FuelEntryEntity>>

    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId ORDER BY timestamp ASC, odometerKm ASC")
    suspend fun getFuelEntriesForVehicleSync(vehicleId: Long): List<FuelEntryEntity>

    @Query("SELECT * FROM fuel_entries ORDER BY timestamp ASC, odometerKm ASC")
    fun getAllEntries(): Flow<List<FuelEntryEntity>>

    @Query("SELECT * FROM fuel_entries ORDER BY timestamp ASC, odometerKm ASC")
    suspend fun getAllEntriesSync(): List<FuelEntryEntity>

    @Query("SELECT * FROM fuel_entries WHERE id = :id LIMIT 1")
    suspend fun getEntryById(id: Long): FuelEntryEntity?

    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId ORDER BY odometerKm DESC, timestamp DESC LIMIT 1")
    suspend fun getLatestEntry(vehicleId: Long): FuelEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: FuelEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<FuelEntryEntity>)

    @Update
    suspend fun updateEntry(entry: FuelEntryEntity)

    @Delete
    suspend fun deleteEntry(entry: FuelEntryEntity)

    @Query("DELETE FROM fuel_entries WHERE vehicleId = :vehicleId")
    suspend fun deleteAllForVehicle(vehicleId: Long)
}

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance_tasks WHERE vehicleId = :vehicleId")
    fun getTasksForVehicle(vehicleId: Long): Flow<List<MaintenanceTaskEntity>>

    @Query("SELECT * FROM maintenance_tasks WHERE vehicleId = :vehicleId")
    suspend fun getTasksForVehicleSync(vehicleId: Long): List<MaintenanceTaskEntity>

    @Query("SELECT * FROM maintenance_tasks")
    suspend fun getAllTasksSync(): List<MaintenanceTaskEntity>

    @Query("SELECT * FROM maintenance_tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: Long): MaintenanceTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: MaintenanceTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<MaintenanceTaskEntity>)

    @Update
    suspend fun updateTask(task: MaintenanceTaskEntity)

    @Delete
    suspend fun deleteTask(task: MaintenanceTaskEntity)
}

@Dao
interface TcoDao {
    @Query("SELECT * FROM tco_expenses WHERE vehicleId = :vehicleId ORDER BY timestamp DESC")
    fun getExpensesForVehicle(vehicleId: Long): Flow<List<TcoExpenseEntity>>

    @Query("SELECT * FROM tco_expenses WHERE vehicleId = :vehicleId ORDER BY timestamp DESC")
    suspend fun getExpensesForVehicleSync(vehicleId: Long): List<TcoExpenseEntity>

    @Query("SELECT * FROM tco_expenses")
    fun getAllExpenses(): Flow<List<TcoExpenseEntity>>

    @Query("SELECT * FROM tco_expenses")
    suspend fun getAllExpensesSync(): List<TcoExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: TcoExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpenses(expenses: List<TcoExpenseEntity>)

    @Delete
    suspend fun deleteExpense(expense: TcoExpenseEntity)
}

@Dao
interface TyreLogDao {
    @Query("SELECT * FROM tyre_pressure_logs WHERE vehicleId = :vehicleId ORDER BY timestamp DESC")
    fun getLogsForVehicle(vehicleId: Long): Flow<List<TyrePressureLogEntity>>

    @Query("SELECT * FROM tyre_pressure_logs WHERE vehicleId = :vehicleId ORDER BY timestamp DESC")
    suspend fun getLogsForVehicleSync(vehicleId: Long): List<TyrePressureLogEntity>

    @Query("SELECT * FROM tyre_pressure_logs")
    suspend fun getAllLogsSync(): List<TyrePressureLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: TyrePressureLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<TyrePressureLogEntity>)

    @Delete
    suspend fun deleteLog(log: TyrePressureLogEntity)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM vehicle_documents WHERE vehicleId = :vehicleId ORDER BY expiryEpochDay ASC")
    fun getDocumentsForVehicle(vehicleId: Long): Flow<List<VehicleDocumentEntity>>

    @Query("SELECT * FROM vehicle_documents")
    suspend fun getAllDocumentsSync(): List<VehicleDocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: VehicleDocumentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocuments(documents: List<VehicleDocumentEntity>)

    @Query("UPDATE vehicle_documents SET remindedLevel = :level WHERE id = :id")
    suspend fun setRemindedLevel(id: Long, level: Int)

    @Delete
    suspend fun deleteDocument(document: VehicleDocumentEntity)
}

@Dao
interface ServiceLogDao {
    @Query("SELECT * FROM service_logs WHERE vehicleId = :vehicleId ORDER BY timestamp DESC")
    fun getLogsForVehicle(vehicleId: Long): Flow<List<ServiceLogEntity>>

    @Query("SELECT * FROM service_logs")
    suspend fun getAllLogsSync(): List<ServiceLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ServiceLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<ServiceLogEntity>)

    @Delete
    suspend fun deleteLog(log: ServiceLogEntity)
}
