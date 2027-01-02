package com.example.motolog.data.vault

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.ServiceLogEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.db.TyrePressureLogEntity
import com.example.motolog.data.db.VehicleDocumentEntity
import com.example.motolog.data.db.VehicleEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Complete, restorable snapshot of the database.
 */
data class FullBackupData(
    val vehicles: List<VehicleEntity> = emptyList(),
    val fuelEntries: List<FuelEntryEntity> = emptyList(),
    val maintenanceTasks: List<MaintenanceTaskEntity> = emptyList(),
    val tcoExpenses: List<TcoExpenseEntity> = emptyList(),
    val tyreLogs: List<TyrePressureLogEntity> = emptyList(),
    val serviceLogs: List<ServiceLogEntity> = emptyList(),
    val documents: List<VehicleDocumentEntity> = emptyList()
) {
    /** Every receipt photo and manual that the records point to. */
    val filePaths: List<String>
        get() = (fuelEntries.mapNotNull { it.receiptImagePath } + vehicles.mapNotNull { it.manualPdfPath }).distinct()

    /** The same records with each file path replaced. */
    fun mapFilePaths(transform: (String) -> String?): FullBackupData = copy(
        fuelEntries = fuelEntries.map { it.copy(receiptImagePath = it.receiptImagePath?.let(transform)) },
        vehicles = vehicles.map { it.copy(manualPdfPath = it.manualPdfPath?.let(transform)) }
    )
}

object DataBackupRestoreManager {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    /**
     * Exports fuel entries and vehicle metadata to CSV (compatible with Fuelio format).
     */
    fun exportToFuelioCsv(vehicle: VehicleEntity, entries: List<FuelEntryEntity>, outputStream: OutputStream) {
        val writer = PrintWriter(outputStream)
        writer.println("## Vehicle: ${vehicle.make} ${vehicle.model} (${vehicle.year})")
        writer.println("## Format: Fuelio-compatible CSV")
        writer.println("Date,Odo (km),Fuel (litres),Full,Price,PricePerLiter,Station,Missed,FuelGrade,Notes")

        for (entry in entries) {
            val dateStr = dateFormat.format(Date(entry.timestamp))
            val fullStr = if (entry.isFullTank) "1" else "0"
            val missedStr = if (entry.isMissedFillUp) "1" else "0"
            val station = sanitizeCsvField(entry.stationName)
            val notes = sanitizeCsvField(entry.notes)

            writer.println("$dateStr,${entry.odometerKm},${entry.fuelVolumeLiters},$fullStr,${entry.totalPricePaid},${entry.pricePerLiter},$station,$missedStr,${entry.fuelGrade},$notes")
        }
        writer.flush()
    }

    /**
     * Keeps unquoted CSV fields safe: strips separators, quotes, and line breaks.
     */
    private fun sanitizeCsvField(value: String?): String {
        return (value ?: "").replace(",", " ").replace("\"", "'").replace("\r", " ").replace("\n", " ").trim()
    }

    /**
     * Removes imported entries that already exist in the ledger, so re-importing the
     * same CSV never duplicates fill-ups. Identity key: odometer + timestamp + volume.
     */
    fun deduplicateImported(
        existing: List<FuelEntryEntity>,
        imported: List<FuelEntryEntity>
    ): List<FuelEntryEntity> {
        val seen = existing.mapTo(HashSet()) { entryKey(it.odometerKm, it.timestamp, it.fuelVolumeLiters) }
        val result = mutableListOf<FuelEntryEntity>()
        for (entry in imported) {
            if (seen.add(entryKey(entry.odometerKm, entry.timestamp, entry.fuelVolumeLiters))) {
                result.add(entry)
            }
        }
        return result
    }

    private fun entryKey(odometerKm: Double, timestamp: Long, volume: Double): String {
        return "%.1f|%d|%.2f".format(Locale.US, odometerKm, timestamp, volume)
    }

    /**
     * Splits one CSV line into tokens, honoring double-quoted fields
     * (Excel exports quoted fields containing commas or decimal commas).
     */
    private fun splitCsvLine(line: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"'); i++
                    } else inQuotes = !inQuotes
                }
                c == ',' && !inQuotes -> { tokens.add(current.toString()); current.clear() }
                else -> current.append(c)
            }
            i++
        }
        tokens.add(current.toString())
        return tokens
    }

    /** Locale-tolerant number parse: Excel-style "12,5" and "12.5" both work. */
    private fun parseCsvDouble(raw: String): Double? {
        return raw.trim().replace(',', '.').toDoubleOrNull()
    }

    /**
     * Imports fuel entries from CSV (handles Fuelio style as well as standard format).
     */
    fun importFromFuelioCsv(inputStream: InputStream, vehicleId: Long): List<FuelEntryEntity> {
        val reader = BufferedReader(inputStream.reader())
        val entries = mutableListOf<FuelEntryEntity>()
        var line: String?

        while (reader.readLine().also { line = it } != null) {
            val trimmed = line!!.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("Date", ignoreCase = true)) {
                continue
            }

            val tokens = splitCsvLine(trimmed)
            if (tokens.size >= 4) {
                try {
                    val dateStr = tokens[0].trim()
                    // An unparseable date used to silently become "now",
                    // corrupting chronology and the dedupe key — skip the row.
                    val timestamp = dateFormat.parse(dateStr)?.time
                        ?: throw IllegalArgumentException("Unparseable date: $dateStr")

                    val odo = parseCsvDouble(tokens[1]) ?: 0.0
                    val fuelVolume = parseCsvDouble(tokens[2]) ?: 0.0
                    val isFull = tokens[3].trim() == "1" || tokens[3].trim().equals("true", ignoreCase = true)
                    val totalPrice = if (tokens.size > 4) parseCsvDouble(tokens[4]) ?: 0.0 else 0.0
                    val pricePerLiter = if (tokens.size > 5) parseCsvDouble(tokens[5]) ?: (if (fuelVolume > 0) totalPrice / fuelVolume else 0.0) else 0.0
                    val station = if (tokens.size > 6 && tokens[6].isNotBlank()) tokens[6].trim() else null
                    val isMissed = if (tokens.size > 7) tokens[7].trim() == "1" || tokens[7].trim().equals("true", ignoreCase = true) else false
                    val fuelGrade = if (tokens.size > 8 && tokens[8].isNotBlank()) tokens[8].trim() else "RON_95"
                    val notes = if (tokens.size > 9 && tokens[9].isNotBlank()) tokens[9].trim() else null

                    entries.add(
                        FuelEntryEntity(
                            vehicleId = vehicleId,
                            timestamp = timestamp,
                            odometerKm = odo,
                            tripDistanceKm = 0.0, // Will be computed by CascadeRecalculator
                            fuelVolumeLiters = fuelVolume,
                            totalPricePaid = totalPrice,
                            pricePerLiter = pricePerLiter,
                            isFullTank = isFull,
                            isMissedFillUp = isMissed,
                            fuelGrade = fuelGrade,
                            stationName = station,
                            notes = notes
                        ).also { entry ->
                            // Reject physically impossible values instead of
                            // poisoning distances, TCO, and stats with them.
                            if (entry.odometerKm <= 0.0 || entry.totalPricePaid < 0.0 ||
                                entry.pricePerLiter < 0.0 || entry.fuelVolumeLiters < 0.0
                            ) {
                                throw IllegalArgumentException("Implausible row values")
                            }
                        }
                    )
                } catch (e: Exception) {
                    // Skip malformed lines safely
                }
            }
        }
        return entries
    }

    /**
     * Full backup as a ZIP file: the records from [exportBackupJson], then the receipt photos and manuals.
     */
    fun exportBackupZip(backup: FullBackupData, outputStream: OutputStream) {
        // A photo that is already gone must not leave its name behind: restoring insists on every file named.
        val present = backup.mapFilePaths { path -> path.takeIf { File(it).isFile } }
        val zip = ZipOutputStream(outputStream)
        zip.putNextEntry(ZipEntry(ZIP_RECORDS))
        exportBackupJson(present, zip)
        present.filePaths.map(::File).distinctBy { it.name }.forEach { file ->
            zip.putNextEntry(ZipEntry(ZIP_FILES + file.name))
            file.inputStream().use { it.copyTo(zip) }
        }
        zip.finish()
    }

    /**
     * Reads the records of a full backup, whether a ZIP file or the plain JSON of older versions.
     * Returns null when the stream is neither.
     */
    fun importBackup(inputStream: InputStream): FullBackupData? {
        val input = inputStream.buffered()
        if (!startsLikeZip(input)) return importBackupJson(input)
        return try {
            val zip = ZipInputStream(input)
            var entry = zip.nextEntry
            while (entry != null && entry.name != ZIP_RECORDS) entry = zip.nextEntry
            if (entry != null) importBackupJson(zip) else null
        } catch (e: IOException) { // damaged
            null
        }
    }

    /**
     * Copies the files called [names] out of a ZIP backup into [newFile], which picks a place for each.
     * Returns where each name went; empty for a plain JSON backup. Throws an [IOException], leaving nothing
     * behind, if a file is missing or damaged or if together they exceed [maxBytes].
     */
    fun extractBackupFiles(
        inputStream: InputStream,
        names: Set<String>,
        maxBytes: Long,
        newFile: (String) -> File
    ): Map<String, File> {
        val input = inputStream.buffered()
        if (!startsLikeZip(input)) return emptyMap()
        val extracted = mutableMapOf<String, File>()
        val zip = ZipInputStream(input)
        val buffer = ByteArray(64 * 1024)
        var left = maxBytes
        try {
            while (true) {
                val entry = zip.nextEntry ?: break
                // A name with a slash is never among the names, so no entry can point outside the vault.
                val name = entry.name.removePrefix(ZIP_FILES)
                if (name == entry.name || name !in names || name in extracted) continue
                val file = newFile(name)
                extracted[name] = file
                file.outputStream().use { out ->
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        left -= count
                        // Counted as it is unpacked: the sizes a ZIP states can be false.
                        if (left < 0) throw IOException("Backup larger than the free space")
                        out.write(buffer, 0, count)
                    }
                }
            }
            if (extracted.size < names.size) throw IOException("Backup is incomplete")
            return extracted
        } catch (e: Exception) {
            extracted.values.forEach { it.delete() }
            throw e
        }
    }

    private fun startsLikeZip(input: InputStream): Boolean {
        input.mark(2)
        val isZip = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        return isZip
    }

    /**
     * Versioned full backup of every table. Restorable via [importBackupJson].
     */
    fun exportBackupJson(backup: FullBackupData, outputStream: OutputStream) {
        val root = JSONObject()
        root.put("format", BACKUP_FORMAT)
        root.put("version", BACKUP_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        root.put("vehicles", JSONArray().apply {
            backup.vehicles.forEach { v ->
                put(JSONObject().apply {
                    put("id", v.id)
                    put("make", v.make)
                    put("model", v.model)
                    put("year", v.year)
                    put("tankCapacityLiters", v.tankCapacityLiters)
                    put("usableReserveVolumeLiters", v.usableReserveVolumeLiters)
                    put("frontTyrePressurePsi", v.frontTyrePressurePsi)
                    put("rearTyrePressurePsi", v.rearTyrePressurePsi)
                    put("currentOdometerKm", v.currentOdometerKm)
                    put("lastUpdatedTimestamp", v.lastUpdatedTimestamp)
                    putOpt("manualPdfPath", v.manualPdfPath)
                    put("isStorageMode", v.isStorageMode)
                    put("storagePrepChecklistJson", v.storagePrepChecklistJson)
                })
            }
        })

        root.put("fuelEntries", JSONArray().apply {
            backup.fuelEntries.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("vehicleId", e.vehicleId)
                    put("timestamp", e.timestamp)
                    put("odometerKm", e.odometerKm)
                    put("tripDistanceKm", e.tripDistanceKm)
                    put("fuelVolumeLiters", e.fuelVolumeLiters)
                    put("totalPricePaid", e.totalPricePaid)
                    put("pricePerLiter", e.pricePerLiter)
                    put("isFullTank", e.isFullTank)
                    put("isMissedFillUp", e.isMissedFillUp)
                    put("fuelGrade", e.fuelGrade)
                    putOpt("stationName", e.stationName)
                    putOpt("latitude", e.latitude)
                    putOpt("longitude", e.longitude)
                    putOpt("receiptImagePath", e.receiptImagePath)
                    putOpt("notes", e.notes)
                })
            }
        })

        root.put("maintenanceTasks", JSONArray().apply {
            backup.maintenanceTasks.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("vehicleId", t.vehicleId)
                    put("title", t.title)
                    put("intervalKm", t.intervalKm)
                    put("intervalMonths", t.intervalMonths)
                    put("lastPerformedOdometerKm", t.lastPerformedOdometerKm)
                    put("lastPerformedTimestamp", t.lastPerformedTimestamp)
                    putOpt("partNumber", t.partNumber)
                    putOpt("shopNotes", t.shopNotes)
                    put("isCustom", t.isCustom)
                })
            }
        })

        root.put("tcoExpenses", JSONArray().apply {
            backup.tcoExpenses.forEach { x ->
                put(JSONObject().apply {
                    put("id", x.id)
                    put("vehicleId", x.vehicleId)
                    put("timestamp", x.timestamp)
                    put("category", x.category)
                    put("amount", x.amount)
                    putOpt("notes", x.notes)
                })
            }
        })

        root.put("tyreLogs", JSONArray().apply {
            backup.tyreLogs.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id)
                    put("vehicleId", l.vehicleId)
                    put("timestamp", l.timestamp)
                    put("odometerKm", l.odometerKm)
                    put("frontPressurePsi", l.frontPressurePsi)
                    put("rearPressurePsi", l.rearPressurePsi)
                    putOpt("notes", l.notes)
                })
            }
        })

        root.put("serviceLogs", JSONArray().apply {
            backup.serviceLogs.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id)
                    put("vehicleId", l.vehicleId)
                    put("taskId", l.taskId)
                    put("timestamp", l.timestamp)
                    put("odometerKm", l.odometerKm)
                    put("cost", l.cost)
                    putOpt("notes", l.notes)
                })
            }
        })

        root.put("documents", JSONArray().apply {
            backup.documents.forEach { d ->
                put(JSONObject().apply {
                    put("id", d.id)
                    put("vehicleId", d.vehicleId)
                    put("type", d.type)
                    put("expiryEpochDay", d.expiryEpochDay)
                    putOpt("number", d.number)
                    put("remindedLevel", d.remindedLevel)
                })
            }
        })

        val writer = PrintWriter(outputStream)
        writer.print(root.toString(2))
        writer.flush()
    }

    /**
     * Parses a backup produced by [exportBackupJson]. Returns null when the stream
     * is not a MotoLog backup, holds no vehicle or comes from a newer version of the app.
     */
    fun importBackupJson(inputStream: InputStream): FullBackupData? {
        return try {
            val content = readText(inputStream) ?: return null
            val root = JSONObject(content)
            if (root.optString("format") != BACKUP_FORMAT || root.optInt("version", 1) > BACKUP_VERSION) return null

            val vehicles = mutableListOf<VehicleEntity>()
            val fuelEntries = mutableListOf<FuelEntryEntity>()
            val maintenanceTasks = mutableListOf<MaintenanceTaskEntity>()
            val tcoExpenses = mutableListOf<TcoExpenseEntity>()
            val tyreLogs = mutableListOf<TyrePressureLogEntity>()
            val serviceLogs = mutableListOf<ServiceLogEntity>()
            val documents = mutableListOf<VehicleDocumentEntity>()

            root.optJSONArray("vehicles")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    vehicles.add(
                        VehicleEntity(
                            id = o.getLong("id"),
                            make = o.getString("make"),
                            model = o.getString("model"),
                            year = o.getInt("year"),
                            tankCapacityLiters = o.getDouble("tankCapacityLiters"),
                            usableReserveVolumeLiters = o.getDouble("usableReserveVolumeLiters"),
                            frontTyrePressurePsi = o.getDouble("frontTyrePressurePsi"),
                            rearTyrePressurePsi = o.getDouble("rearTyrePressurePsi"),
                            currentOdometerKm = o.getDouble("currentOdometerKm"),
                            lastUpdatedTimestamp = o.getLong("lastUpdatedTimestamp"),
                            manualPdfPath = o.optString("manualPdfPath").takeIf { it.isNotEmpty() },
                            isStorageMode = o.getBoolean("isStorageMode"),
                            storagePrepChecklistJson = o.optString(
                                "storagePrepChecklistJson",
                                "{\"fuelStabilizer\":false,\"batteryTender\":false,\"tyreOverinflation\":false}"
                            )
                        )
                    )
                }
            }

            root.optJSONArray("fuelEntries")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    fuelEntries.add(
                        FuelEntryEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            timestamp = o.getLong("timestamp"),
                            odometerKm = o.getDouble("odometerKm"),
                            tripDistanceKm = o.getDouble("tripDistanceKm"),
                            fuelVolumeLiters = o.getDouble("fuelVolumeLiters"),
                            totalPricePaid = o.getDouble("totalPricePaid"),
                            pricePerLiter = o.getDouble("pricePerLiter"),
                            isFullTank = o.getBoolean("isFullTank"),
                            isMissedFillUp = o.getBoolean("isMissedFillUp"),
                            fuelGrade = o.optString("fuelGrade", "RON_95"),
                            stationName = o.optString("stationName").takeIf { it.isNotEmpty() },
                            latitude = if (o.has("latitude") && !o.isNull("latitude")) o.getDouble("latitude") else null,
                            longitude = if (o.has("longitude") && !o.isNull("longitude")) o.getDouble("longitude") else null,
                            receiptImagePath = o.optString("receiptImagePath").takeIf { it.isNotEmpty() },
                            notes = o.optString("notes").takeIf { it.isNotEmpty() }
                        )
                    )
                }
            }

            root.optJSONArray("maintenanceTasks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    maintenanceTasks.add(
                        MaintenanceTaskEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            title = o.getString("title"),
                            intervalKm = o.getDouble("intervalKm"),
                            intervalMonths = o.getInt("intervalMonths"),
                            lastPerformedOdometerKm = o.getDouble("lastPerformedOdometerKm"),
                            lastPerformedTimestamp = o.getLong("lastPerformedTimestamp"),
                            partNumber = o.optString("partNumber").takeIf { it.isNotEmpty() },
                            shopNotes = o.optString("shopNotes").takeIf { it.isNotEmpty() },
                            isCustom = o.getBoolean("isCustom")
                        )
                    )
                }
            }

            root.optJSONArray("tcoExpenses")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    tcoExpenses.add(
                        TcoExpenseEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            timestamp = o.getLong("timestamp"),
                            category = o.getString("category"),
                            amount = o.getDouble("amount"),
                            notes = o.optString("notes").takeIf { it.isNotEmpty() }
                        )
                    )
                }
            }

            root.optJSONArray("tyreLogs")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    tyreLogs.add(
                        TyrePressureLogEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            timestamp = o.getLong("timestamp"),
                            odometerKm = o.getDouble("odometerKm"),
                            frontPressurePsi = o.getDouble("frontPressurePsi"),
                            rearPressurePsi = o.getDouble("rearPressurePsi"),
                            notes = o.optString("notes").takeIf { it.isNotEmpty() }
                        )
                    )
                }
            }

            root.optJSONArray("serviceLogs")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    serviceLogs.add(
                        ServiceLogEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            taskId = o.getLong("taskId"),
                            timestamp = o.getLong("timestamp"),
                            odometerKm = o.getDouble("odometerKm"),
                            cost = o.getDouble("cost"),
                            notes = o.optString("notes").takeIf { it.isNotEmpty() }
                        )
                    )
                }
            }

            root.optJSONArray("documents")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    documents.add(
                        VehicleDocumentEntity(
                            id = o.getLong("id"),
                            vehicleId = o.getLong("vehicleId"),
                            type = o.getString("type"),
                            expiryEpochDay = o.getLong("expiryEpochDay"),
                            number = o.optString("number").takeIf { it.isNotEmpty() },
                            remindedLevel = o.getInt("remindedLevel")
                        )
                    )
                }
            }

            if (vehicles.isEmpty()) return null

            FullBackupData(
                vehicles = vehicles,
                fuelEntries = fuelEntries,
                maintenanceTasks = maintenanceTasks,
                tcoExpenses = tcoExpenses,
                tyreLogs = tyreLogs,
                serviceLogs = serviceLogs,
                documents = documents
            )
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) { // within the limit, yet too much for this phone
            null
        }
    }

    /** Null if it is far longer than any real backup. */
    private fun readText(inputStream: InputStream): String? {
        val reader = inputStream.reader()
        val text = StringBuilder()
        val buffer = CharArray(64 * 1024)
        while (text.length <= MAX_RECORDS) {
            val count = reader.read(buffer)
            if (count < 0) return text.toString()
            text.append(buffer, 0, count)
        }
        return null
    }

    private const val MAX_RECORDS = 32 shl 20 // characters, some 50,000 fill-ups
    private const val BACKUP_FORMAT = "motolog-backup"
    private const val BACKUP_VERSION = 3
    private const val ZIP_RECORDS = "backup.json"
    private const val ZIP_FILES = "files/"
}
