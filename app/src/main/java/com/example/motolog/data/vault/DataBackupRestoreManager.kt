package com.example.motolog.data.vault

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.ServiceLogEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.db.TyrePressureLogEntity
import com.example.motolog.data.db.VehicleEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.*

/**
 * Complete, restorable snapshot of the database.
 */
data class FullBackupData(
    val vehicles: List<VehicleEntity> = emptyList(),
    val fuelEntries: List<FuelEntryEntity> = emptyList(),
    val maintenanceTasks: List<MaintenanceTaskEntity> = emptyList(),
    val tcoExpenses: List<TcoExpenseEntity> = emptyList(),
    val tyreLogs: List<TyrePressureLogEntity> = emptyList(),
    val serviceLogs: List<ServiceLogEntity> = emptyList()
)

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

        val writer = PrintWriter(outputStream)
        writer.print(root.toString(2))
        writer.flush()
    }

    /**
     * Parses a backup produced by [exportBackupJson]. Returns null when the stream
     * is not a MotoLog backup or the format version is unknown.
     */
    fun importBackupJson(inputStream: InputStream): FullBackupData? {
        return try {
            val content = inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(content)
            if (root.optString("format") != BACKUP_FORMAT) return null

            val vehicles = mutableListOf<VehicleEntity>()
            val fuelEntries = mutableListOf<FuelEntryEntity>()
            val maintenanceTasks = mutableListOf<MaintenanceTaskEntity>()
            val tcoExpenses = mutableListOf<TcoExpenseEntity>()
            val tyreLogs = mutableListOf<TyrePressureLogEntity>()
            val serviceLogs = mutableListOf<ServiceLogEntity>()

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

            FullBackupData(
                vehicles = vehicles,
                fuelEntries = fuelEntries,
                maintenanceTasks = maintenanceTasks,
                tcoExpenses = tcoExpenses,
                tyreLogs = tyreLogs,
                serviceLogs = serviceLogs
            )
        } catch (e: Exception) {
            null
        }
    }

    private const val BACKUP_FORMAT = "motolog-backup"
    private const val BACKUP_VERSION = 2
}
