package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.VehicleDocumentEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.vault.DataBackupRestoreManager
import com.example.motolog.data.vault.FullBackupData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val photo = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val manual = "%PDF-1.4 manual".toByteArray()

    private fun file(name: String, bytes: ByteArray) = File(folder.root, name).apply { writeBytes(bytes) }.absolutePath

    private fun vehicle(manualPath: String? = null) = VehicleEntity(
        id = 4, make = "Royal Enfield", model = "Classic 350", year = 2021,
        tankCapacityLiters = 13.0, usableReserveVolumeLiters = 2.6, manualPdfPath = manualPath
    )

    private fun fill(id: Long, receipt: String? = null) = FuelEntryEntity(
        id = id, vehicleId = 4, timestamp = 1_700_000_000_000 + id, odometerKm = 1000.0 * id, tripDistanceKm = 300.0,
        fuelVolumeLiters = 9.0, totalPricePaid = 950.0, pricePerLiter = 105.5, receiptImagePath = receipt
    )

    private fun backup() = FullBackupData(
        vehicles = listOf(vehicle(file("manual_vehicle_4.pdf", manual))),
        fuelEntries = listOf(fill(1, file("receipt_1.jpg", photo)), fill(2)),
        documents = listOf(
            VehicleDocumentEntity(id = 9, vehicleId = 4, type = "INSURANCE", expiryEpochDay = 20_900, number = "P/12 \"a\"", remindedLevel = 2)
        )
    )

    private fun zip(backup: FullBackupData) = ByteArrayOutputStream().also { DataBackupRestoreManager.exportBackupZip(backup, it) }.toByteArray()

    private fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
    }.toByteArray()

    private val target by lazy { folder.newFolder("restored") }

    private fun extract(bytes: ByteArray, names: Set<String>, maxBytes: Long = Long.MAX_VALUE) =
        DataBackupRestoreManager.extractBackupFiles(bytes.inputStream(), names, maxBytes) { File(target, "new_$it") }

    @Test
    fun `a zip backup brings back records, photos and manuals`() {
        val original = backup()
        val bytes = zip(original)
        val records = DataBackupRestoreManager.importBackup(bytes.inputStream())!!
        assertEquals(original, records)

        val files = extract(bytes, records.filePaths.map { File(it).name }.toSet())
        assertArrayEquals(photo, files.getValue("receipt_1.jpg").readBytes())
        assertArrayEquals(manual, files.getValue("manual_vehicle_4.pdf").readBytes())
    }

    @Test
    fun `a photo that is already gone does not spoil the backup`() {
        val original = backup().copy(fuelEntries = listOf(fill(1, File(folder.root, "lost.jpg").absolutePath)))
        val bytes = zip(original)
        val records = DataBackupRestoreManager.importBackup(bytes.inputStream())!!
        assertNull(records.fuelEntries.single().receiptImagePath)
        assertEquals(1, extract(bytes, records.filePaths.map { File(it).name }.toSet()).size)
    }

    @Test
    fun `a json backup of version 2 still opens`() {
        // As version 2.0.0 of the app wrote it: no documents
        val json = """{"format":"motolog-backup","version":2,"exportedAt":1700000000000,
            "vehicles":[{"id":1,"make":"Honda","model":"CB350","year":2022,"tankCapacityLiters":15,"usableReserveVolumeLiters":3,
              "frontTyrePressurePsi":32,"rearTyrePressurePsi":36,"currentOdometerKm":5200.5,"lastUpdatedTimestamp":1700000000000,
              "isStorageMode":false,"storagePrepChecklistJson":"{}"}],
            "fuelEntries":[{"id":3,"vehicleId":1,"timestamp":1690000000000,"odometerKm":5200.5,"tripDistanceKm":320,"fuelVolumeLiters":9.5,
              "totalPricePaid":1000,"pricePerLiter":105.26,"isFullTank":true,"isMissedFillUp":false,"fuelGrade":"RON_95",
              "receiptImagePath":"/data/user/0/x/files/receipts/r.jpg"}],
            "maintenanceTasks":[],"tcoExpenses":[{"id":1,"vehicleId":1,"timestamp":1690000000000,"category":"Tolls","amount":80}],
            "tyreLogs":[],"serviceLogs":[]}"""
        val records = DataBackupRestoreManager.importBackup(json.byteInputStream())!!
        assertEquals(5200.5, records.vehicles.single().currentOdometerKm, 0.0)
        assertEquals(1, records.fuelEntries.size)
        assertEquals(80.0, records.tcoExpenses.single().amount, 0.0)
        assertTrue(records.documents.isEmpty())
        // It holds no files, and that is not an error
        assertTrue(extract(json.toByteArray(), setOf("r.jpg")).isEmpty())
    }

    @Test
    fun `what is not a backup is refused`() {
        val vehicles = """"vehicles":[]"""
        for (bytes in listOf(
            "hello".toByteArray(), ByteArray(0), "PK".toByteArray(), zip("other.txt" to "x".toByteArray()),
            zip("backup.json" to "{}".toByteArray()),
            """{"format":"motolog-backup","version":3,$vehicles}""".toByteArray(), // would only erase everything
            zip(backup()).copyOf(40)
        )) assertNull(DataBackupRestoreManager.importBackup(bytes.inputStream()))
    }

    @Test
    fun `a backup from a newer app is refused`() {
        val json = ByteArrayOutputStream().also { DataBackupRestoreManager.exportBackupJson(backup(), it) }.toString("UTF-8")
        assertNotNull(DataBackupRestoreManager.importBackupJson(json.byteInputStream()))
        assertNull(DataBackupRestoreManager.importBackupJson(json.replace("\"version\": 3", "\"version\": 4").byteInputStream()))
    }

    @Test
    fun `no entry can be written outside the vault or uninvited`() {
        val bytes = zip(
            "files/../../evil.jpg" to photo, "files/a/evil.jpg" to photo, "files/..\\evil.jpg" to photo, "/files/evil.jpg" to photo,
            "evil.jpg" to photo, "files/uninvited.jpg" to photo, "files/good.jpg" to photo
        )
        assertEquals(setOf("good.jpg"), extract(bytes, setOf("good.jpg")).keys)
        assertEquals(listOf("new_good.jpg"), target.list()!!.toList())
        assertThrows(IOException::class.java) { extract(bytes, setOf("good.jpg", "evil.jpg")) }
    }

    @Test
    fun `a backup that is too large, cut off or incomplete leaves nothing behind`() {
        val bytes = zip(backup())
        val names = setOf("receipt_1.jpg", "manual_vehicle_4.pdf")
        assertThrows(IOException::class.java) { extract(bytes, names, maxBytes = photo.size - 1L) }
        assertThrows(IOException::class.java) { extract(bytes.copyOf(bytes.size / 2), names) }
        assertThrows(IOException::class.java) { extract(bytes, names + "missing.jpg") }
        assertFalse(target.list()!!.any())
        assertEquals(2, extract(bytes, names, maxBytes = photo.size + manual.size.toLong()).size)
    }
}
