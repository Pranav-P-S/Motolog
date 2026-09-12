package com.example.motolog.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        VehicleEntity::class,
        FuelEntryEntity::class,
        MaintenanceTaskEntity::class,
        TcoExpenseEntity::class,
        TyrePressureLogEntity::class,
        ServiceLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MotoLogDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun fuelEntryDao(): FuelEntryDao
    abstract fun maintenanceDao(): MaintenanceDao
    abstract fun tcoDao(): TcoDao
    abstract fun tyreLogDao(): TyreLogDao
    abstract fun serviceLogDao(): ServiceLogDao

    companion object {
        @Volatile
        private var INSTANCE: MotoLogDatabase? = null

        /**
         * v2 adds service_logs, an append-only history of completed service events.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `service_logs` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`vehicleId` INTEGER NOT NULL, " +
                        "`taskId` INTEGER NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`odometerKm` REAL NOT NULL, " +
                        "`cost` REAL NOT NULL, " +
                        "`notes` TEXT, " +
                        "FOREIGN KEY(`vehicleId`) REFERENCES `vehicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`taskId`) REFERENCES `maintenance_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_logs_vehicleId` ON `service_logs` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_logs_taskId` ON `service_logs` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_logs_timestamp` ON `service_logs` (`timestamp`)")
            }
        }

        fun getInstance(context: Context): MotoLogDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MotoLogDatabase::class.java,
                    "motolog.db"
                ).addMigrations(MIGRATION_1_2).build()
                INSTANCE = instance
                instance
            }
        }

        fun getDefaultMaintenanceTasks(vehicleId: Long, baseOdometerKm: Double = 0.0): List<MaintenanceTaskEntity> {
            val now = System.currentTimeMillis()
            return listOf(
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Front Brake", intervalKm = 10000.0, intervalMonths = 12, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Back Brake", intervalKm = 10000.0, intervalMonths = 12, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Engine Oil", intervalKm = 5000.0, intervalMonths = 6, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Front Brake Fluid", intervalKm = 10000.0, intervalMonths = 24, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Back Brake Fluid", intervalKm = 10000.0, intervalMonths = 24, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Chain Oil/Lube", intervalKm = 800.0, intervalMonths = 1, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Air Filter", intervalKm = 10000.0, intervalMonths = 12, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Coolant", intervalKm = 15000.0, intervalMonths = 24, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Clutch", intervalKm = 10000.0, intervalMonths = 12, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now),
                MaintenanceTaskEntity(vehicleId = vehicleId, title = "Tires", intervalKm = 10000.0, intervalMonths = 24, lastPerformedOdometerKm = baseOdometerKm, lastPerformedTimestamp = now)
            )
        }
    }
}
