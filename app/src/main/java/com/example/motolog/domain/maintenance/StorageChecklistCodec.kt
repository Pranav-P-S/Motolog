package com.example.motolog.domain.maintenance

/**
 * Serializes the seasonal storage prep checklist to/from the compact JSON form persisted
 * on [com.example.motolog.data.db.VehicleEntity.storagePrepChecklistJson].
 *
 * Pure Kotlin (no org.json) so it stays unit-testable on the JVM. Decoding is
 * key-based and order-independent, and tolerates unknown keys and whitespace.
 */
object StorageChecklistCodec {

    fun encode(checklist: StoragePrepChecklist): String {
        return buildString {
            append("{")
            append("\"fuelStabilizer\":").append(checklist.fuelStabilizer).append(",")
            append("\"batteryTender\":").append(checklist.batteryTender).append(",")
            append("\"tyreOverinflation\":").append(checklist.tyreOverinflation)
            append("}")
        }
    }

    fun decode(json: String?): StoragePrepChecklist {
        if (json.isNullOrBlank()) return StoragePrepChecklist()
        return StoragePrepChecklist(
            fuelStabilizer = readFlag(json, "fuelStabilizer"),
            batteryTender = readFlag(json, "batteryTender"),
            tyreOverinflation = readFlag(json, "tyreOverinflation")
        )
    }

    private fun readFlag(json: String, key: String): Boolean {
        val regex = Regex("\"$key\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE)
        return regex.find(json)?.groupValues?.get(1)?.equals("true", ignoreCase = true) ?: false
    }
}
