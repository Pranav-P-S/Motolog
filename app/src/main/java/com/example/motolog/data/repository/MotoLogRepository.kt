package com.example.motolog.data.repository

import androidx.room.withTransaction
import com.example.motolog.data.db.*
import com.example.motolog.data.vault.FullBackupData
import com.example.motolog.domain.fuel.CascadeRecalculator
import com.example.motolog.domain.fuel.FuelCalculationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MotoLogRepository(private val database: MotoLogDatabase) {
    private val vehicleDao = database.vehicleDao()
    private val fuelEntryDao = database.fuelEntryDao()
    private val maintenanceDao = database.maintenanceDao()
    private val tcoDao = database.tcoDao()
    private val tyreLogDao = database.tyreLogDao()
    private val cascadeRecalculator = CascadeRecalculator(fuelEntryDao, vehicleDao)

    // Vehicle operations
    fun getAllVehicles(): Flow<List<VehicleEntity>> = vehicleDao.getAllVehicles()
    fun observeVehicle(id: Long): Flow<VehicleEntity?> = vehicleDao.observeVehicleById(id)
    suspend fun getVehicle(id: Long): VehicleEntity? = vehicleDao.getVehicleById(id)
    suspend fun getLatestVehicle(): VehicleEntity? = vehicleDao.getLatestVehicle()
    suspend fun getVehicleCount(): Int = vehicleDao.getVehicleCount()

    suspend fun insertVehicle(vehicle: VehicleEntity): Long {
        val vehicleId = vehicleDao.insertVehicle(vehicle)
        // Automatically populate the 10 default maintenance tasks
        val defaultTasks = MotoLogDatabase.getDefaultMaintenanceTasks(vehicleId, vehicle.currentOdometerKm)
        maintenanceDao.insertTasks(defaultTasks)
        return vehicleId
    }

    suspend fun updateVehicle(vehicle: VehicleEntity) {
        vehicleDao.updateVehicle(vehicle.copy(lastUpdatedTimestamp = System.currentTimeMillis()))
    }

    suspend fun deleteVehicle(vehicle: VehicleEntity) {
        vehicleDao.deleteVehicle(vehicle)
    }

    // Fuel Entry operations with Cascade Recalculation
    fun getFuelEntries(vehicleId: Long): Flow<List<FuelEntryEntity>> =
        fuelEntryDao.getFuelEntriesForVehicle(vehicleId)

    suspend fun getFuelEntriesSync(vehicleId: Long): List<FuelEntryEntity> =
        fuelEntryDao.getFuelEntriesForVehicleSync(vehicleId)

    suspend fun insertFuelEntry(entry: FuelEntryEntity): Long = database.withTransaction {
        val id = fuelEntryDao.insertEntry(entry)
        cascadeRecalculator.recalculateForVehicle(entry.vehicleId)
        id
    }

    /**
     * Inserts a batch of entries (e.g. CSV import) with a single cascade recalculation
     * at the end instead of one per row.
     */
    suspend fun insertFuelEntries(entries: List<FuelEntryEntity>) {
        if (entries.isEmpty()) return
        database.withTransaction {
            fuelEntryDao.insertEntries(entries)
            cascadeRecalculator.recalculateForVehicle(entries.first().vehicleId)
        }
    }

    suspend fun updateFuelEntry(entry: FuelEntryEntity) = database.withTransaction {
        fuelEntryDao.updateEntry(entry)
        cascadeRecalculator.recalculateForVehicle(entry.vehicleId)
    }

    suspend fun deleteFuelEntry(entry: FuelEntryEntity) = database.withTransaction {
        fuelEntryDao.deleteEntry(entry)
        cascadeRecalculator.recalculateForVehicle(entry.vehicleId)
    }

    // Maintenance operations
    fun getMaintenanceTasks(vehicleId: Long): Flow<List<MaintenanceTaskEntity>> =
        maintenanceDao.getTasksForVehicle(vehicleId)

    suspend fun getMaintenanceTasksSync(vehicleId: Long): List<MaintenanceTaskEntity> =
        maintenanceDao.getTasksForVehicleSync(vehicleId)

    suspend fun insertMaintenanceTask(task: MaintenanceTaskEntity): Long =
        maintenanceDao.insertTask(task)

    suspend fun updateMaintenanceTask(task: MaintenanceTaskEntity) {
        maintenanceDao.updateTask(task)
    }

    suspend fun deleteMaintenanceTask(task: MaintenanceTaskEntity) {
        maintenanceDao.deleteTask(task)
    }

    suspend fun recordServicePerformed(taskId: Long, currentOdo: Double) {
        val task = maintenanceDao.getTaskById(taskId) ?: return
        maintenanceDao.updateTask(
            task.copy(
                lastPerformedOdometerKm = currentOdo,
                lastPerformedTimestamp = System.currentTimeMillis()
            )
        )
        // Append to the immutable service history
        appendServiceHistory(task, currentOdo)
    }

    private suspend fun appendServiceHistory(task: MaintenanceTaskEntity, currentOdo: Double) {
        database.serviceLogDao().insertLog(
            ServiceLogEntity(
                vehicleId = task.vehicleId,
                taskId = task.id,
                odometerKm = currentOdo,
                notes = task.shopNotes
            )
        )
    }

    // Service history
    fun getServiceLogs(vehicleId: Long): Flow<List<ServiceLogEntity>> =
        database.serviceLogDao().getLogsForVehicle(vehicleId)

    suspend fun insertServiceLog(log: ServiceLogEntity): Long =
        database.serviceLogDao().insertLog(log)

    // Documents with an expiry date
    fun getDocuments(vehicleId: Long): Flow<List<VehicleDocumentEntity>> =
        database.documentDao().getDocumentsForVehicle(vehicleId)

    suspend fun saveDocument(document: VehicleDocumentEntity): Long =
        database.documentDao().insertDocument(document)

    suspend fun deleteDocument(document: VehicleDocumentEntity) =
        database.documentDao().deleteDocument(document)

    // Every vehicle at once, to compare them
    fun getAllFuelEntries(): Flow<List<FuelEntryEntity>> = fuelEntryDao.getAllEntries()
    fun getAllTcoExpenses(): Flow<List<TcoExpenseEntity>> = tcoDao.getAllExpenses()

    // Full backup / restore
    suspend fun exportAllData(): FullBackupData = withContext(Dispatchers.IO) {
        FullBackupData(
            vehicles = vehicleDao.getAllVehiclesSync(),
            fuelEntries = fuelEntryDao.getAllEntriesSync(),
            maintenanceTasks = maintenanceDao.getAllTasksSync(),
            tcoExpenses = tcoDao.getAllExpensesSync(),
            tyreLogs = tyreLogDao.getAllLogsSync(),
            serviceLogs = database.serviceLogDao().getAllLogsSync(),
            documents = database.documentDao().getAllDocumentsSync()
        )
    }

    /**
     * Wipes the database and reinstates the backup inside a single transaction.
     * Vehicle ids cascade-delete every child row, so deleting vehicles first is a full reset.
     * Backups leave out each fill-up's economy, so it is worked out again.
     */
    suspend fun restoreAllData(data: FullBackupData) = withContext(Dispatchers.IO) {
        database.withTransaction {
            vehicleDao.deleteAllVehicles()
            vehicleDao.insertVehicles(data.vehicles)
            maintenanceDao.insertTasks(data.maintenanceTasks)
            fuelEntryDao.insertEntries(
                data.fuelEntries.groupBy { it.vehicleId }.values.flatMap(FuelCalculationEngine::recalculateEntries)
            )
            tcoDao.insertExpenses(data.tcoExpenses)
            tyreLogDao.insertLogs(data.tyreLogs)
            database.serviceLogDao().insertLogs(data.serviceLogs)
            database.documentDao().insertDocuments(data.documents)
        }
    }

    // TCO operations
    fun getTcoExpenses(vehicleId: Long): Flow<List<TcoExpenseEntity>> =
        tcoDao.getExpensesForVehicle(vehicleId)

    suspend fun getTcoExpensesSync(vehicleId: Long): List<TcoExpenseEntity> =
        tcoDao.getExpensesForVehicleSync(vehicleId)

    suspend fun insertTcoExpense(expense: TcoExpenseEntity): Long =
        tcoDao.insertExpense(expense)

    suspend fun deleteTcoExpense(expense: TcoExpenseEntity) =
        tcoDao.deleteExpense(expense)

    // Tyre pressure logs
    fun getTyreLogs(vehicleId: Long): Flow<List<TyrePressureLogEntity>> =
        tyreLogDao.getLogsForVehicle(vehicleId)

    suspend fun getTyreLogsSync(vehicleId: Long): List<TyrePressureLogEntity> =
        tyreLogDao.getLogsForVehicleSync(vehicleId)

    suspend fun insertTyreLog(log: TyrePressureLogEntity): Long =
        tyreLogDao.insertLog(log)

    suspend fun deleteTyreLog(log: TyrePressureLogEntity) =
        tyreLogDao.deleteLog(log)
}
