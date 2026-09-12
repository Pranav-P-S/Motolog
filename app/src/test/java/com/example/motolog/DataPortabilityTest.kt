package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.vault.DataBackupRestoreManager
import com.example.motolog.data.vault.FullBackupData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class DataPortabilityTest {

    @Test
    fun testFuelioCsvExportAndImportRoundTrip() {
        val vehicle = VehicleEntity(
            id = 1,
            make = "Yamaha",
            model = "MT-07",
            year = 2023,
            tankCapacityLiters = 14.0,
            usableReserveVolumeLiters = 2.7
        )

        val entries = listOf(
            FuelEntryEntity(
                id = 1,
                vehicleId = 1,
                timestamp = 1672531199000L,
                odometerKm = 1000.0,
                tripDistanceKm = 0.0,
                fuelVolumeLiters = 10.5,
                totalPricePaid = 21.0,
                pricePerLiter = 2.0,
                isFullTank = true,
                isMissedFillUp = false,
                fuelGrade = "RON_95",
                stationName = "Shell Downtown",
                notes = "First fill"
            ),
            FuelEntryEntity(
                id = 2,
                vehicleId = 1,
                timestamp = 1672617599000L,
                odometerKm = 1250.0,
                tripDistanceKm = 250.0,
                fuelVolumeLiters = 9.8,
                totalPricePaid = 20.58,
                pricePerLiter = 2.1,
                isFullTank = true,
                isMissedFillUp = false,
                fuelGrade = "RON_98",
                stationName = "BP Highway",
                notes = "Highway tour"
            )
        )

        val outputStream = ByteArrayOutputStream()
        DataBackupRestoreManager.exportToFuelioCsv(vehicle, entries, outputStream)
        val csvData = outputStream.toByteArray()

        assertTrue(csvData.isNotEmpty())
        val csvString = String(csvData)
        assertTrue(csvString.contains("## Format: Fuelio-compatible CSV"))
        assertTrue(csvString.contains("1000.0"))
        assertTrue(csvString.contains("1250.0"))

        // Import back
        val inputStream = ByteArrayInputStream(csvData)
        val imported = DataBackupRestoreManager.importFromFuelioCsv(inputStream, vehicleId = 1)

        assertEquals(2, imported.size)
        assertEquals(1000.0, imported[0].odometerKm, 0.001)
        assertEquals(10.5, imported[0].fuelVolumeLiters, 0.001)
        assertEquals(1250.0, imported[1].odometerKm, 0.001)
        assertEquals(9.8, imported[1].fuelVolumeLiters, 0.001)
    }

    @Test
    fun testJsonBackupAndRestoreRoundTrip() {
        val vehicle = VehicleEntity(
            id = 1,
            make = "Honda",
            model = "CB500X",
            year = 2022,
            tankCapacityLiters = 17.5,
            usableReserveVolumeLiters = 3.2,
            currentOdometerKm = 4200.0
        )
        val entry = FuelEntryEntity(
            id = 1,
            vehicleId = 1,
            timestamp = 1672531199000L,
            odometerKm = 500.0,
            tripDistanceKm = 0.0,
            fuelVolumeLiters = 12.0,
            totalPricePaid = 24.0,
            pricePerLiter = 2.0,
            stationName = "Shell",
            latitude = 12.34,
            longitude = 56.78
        )
        val task = MaintenanceTaskEntity(
            id = 1, vehicleId = 1, title = "Engine Oil", intervalKm = 5000.0, intervalMonths = 6
        )
        val backup = FullBackupData(
            vehicles = listOf(vehicle),
            fuelEntries = listOf(entry),
            maintenanceTasks = listOf(task)
        )

        val outputStream = ByteArrayOutputStream()
        DataBackupRestoreManager.exportBackupJson(backup, outputStream)
        val jsonString = String(outputStream.toByteArray())

        assertTrue(jsonString.contains("\"format\": \"motolog-backup\""))
        assertTrue(jsonString.contains("\"make\": \"Honda\""))

        val restored = DataBackupRestoreManager.importBackupJson(ByteArrayInputStream(jsonString.toByteArray()))
        assertNotNull(restored)
        assertEquals(1, restored!!.vehicles.size)
        assertEquals("Honda", restored.vehicles[0].make)
        assertEquals(4200.0, restored.vehicles[0].currentOdometerKm, 0.001)
        assertEquals(1, restored.fuelEntries.size)
        assertEquals("Shell", restored.fuelEntries[0].stationName)
        assertEquals(12.34, restored.fuelEntries[0].latitude!!, 0.001)
        assertEquals(1, restored.maintenanceTasks.size)
        assertEquals("Engine Oil", restored.maintenanceTasks[0].title)
    }

    @Test
    fun testImportRejectsNonBackupJson() {
        val garbage = ByteArrayInputStream("{\"hello\": \"world\"}".toByteArray())
        assertNull(DataBackupRestoreManager.importBackupJson(garbage))
        val broken = ByteArrayInputStream("this is not json".toByteArray())
        assertNull(DataBackupRestoreManager.importBackupJson(broken))
    }

    @Test
    fun testImportDeduplication() {
        val existing = listOf(
            FuelEntryEntity(id = 1, vehicleId = 1, timestamp = 1000L, odometerKm = 1000.0, tripDistanceKm = 0.0, fuelVolumeLiters = 10.0, totalPricePaid = 20.0, pricePerLiter = 2.0),
            FuelEntryEntity(id = 2, vehicleId = 1, timestamp = 2000L, odometerKm = 1250.0, tripDistanceKm = 250.0, fuelVolumeLiters = 9.5, totalPricePaid = 19.0, pricePerLiter = 2.0)
        )

        // Import contains one exact duplicate of an existing row, one duplicate within
        // the import batch itself, and two genuinely new rows.
        val imported = listOf(
            FuelEntryEntity(vehicleId = 1, timestamp = 1000L, odometerKm = 1000.0, tripDistanceKm = 0.0, fuelVolumeLiters = 10.0, totalPricePaid = 20.0, pricePerLiter = 2.0),
            FuelEntryEntity(vehicleId = 1, timestamp = 3000L, odometerKm = 1400.0, tripDistanceKm = 150.0, fuelVolumeLiters = 8.0, totalPricePaid = 16.0, pricePerLiter = 2.0),
            FuelEntryEntity(vehicleId = 1, timestamp = 3000L, odometerKm = 1400.0, tripDistanceKm = 150.0, fuelVolumeLiters = 8.0, totalPricePaid = 16.0, pricePerLiter = 2.0),
            FuelEntryEntity(vehicleId = 1, timestamp = 4000L, odometerKm = 1600.0, tripDistanceKm = 200.0, fuelVolumeLiters = 9.0, totalPricePaid = 18.0, pricePerLiter = 2.0)
        )

        val fresh = DataBackupRestoreManager.deduplicateImported(existing, imported)
        assertEquals(2, fresh.size)
        assertEquals(1400.0, fresh[0].odometerKm, 0.001)
        assertEquals(1600.0, fresh[1].odometerKm, 0.001)
    }
}
