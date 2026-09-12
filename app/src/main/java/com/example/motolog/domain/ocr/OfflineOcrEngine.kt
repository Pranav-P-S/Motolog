package com.example.motolog.domain.ocr

import java.util.regex.Pattern

/**
 * Semantic parser for text captured from fuel dispensers, receipts, and odometer displays.
 *
 * NOTE ON SCOPE: this object only PARSES text — it does not recognize digits from bitmaps.
 * An earlier revision fabricated canned recognition results ("ODO 024890 km", "TOTAL: 23.13")
 * from image statistics and auto-filled them into the fuel entry form, silently corrupting
 * the ledger. The fabricated recognizer was removed; wire a real on-device recognition
 * backend (e.g. ML Kit text recognition) in front of [parseVisionText] to restore the
 * scan-to-fill feature.
 */
enum class OcrScanType {
    DISPENSER,
    RECEIPT,
    ODOMETER,
    UNKNOWN
}

data class OcrScanResult(
    val scanType: OcrScanType,
    val detectedOdometer: Double? = null,
    val detectedVolumeLiters: Double? = null,
    val detectedPricePerLiter: Double? = null,
    val detectedTotalPrice: Double? = null,
    val rawText: String = ""
)

object OfflineOcrEngine {

    /**
     * Robust semantic parsing to identify numeric entities:
     * - Odometer readings (4-6 digit integers)
     * - Fuel volume (1.0 to 50.0 liters for motorcycles)
     * - Unit rate ($/L)
     * - Total price paid
     */
    fun parseVisionText(text: String): OcrScanResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lowerText = text.lowercase()

        val isReceipt = lowerText.contains("tax") || lowerText.contains("receipt") || lowerText.contains("invoice") || lowerText.contains("sale")
        val isOdometer = lowerText.contains("odo") || lowerText.contains("km") || lowerText.contains("trip") || (lines.size <= 2 && text.replace("[^0-9]".toRegex(), "").length in 4..6)
        val isDispenser = lowerText.contains("pump") || lowerText.contains("litres") || lowerText.contains("volume") || lowerText.contains("price/l") || lowerText.contains("rate")

        var detectedOdo: Double? = null
        var detectedVolume: Double? = null
        var detectedRate: Double? = null
        var detectedTotal: Double? = null

        val decimalRegex = Pattern.compile("\\b(\\d+[.,]\\d{1,3})\\b")
        val integerRegex = Pattern.compile("\\b(\\d{4,6})\\b")

        if (isOdometer) {
            val matcher = integerRegex.matcher(text)
            if (matcher.find()) {
                detectedOdo = matcher.group(1)?.toDoubleOrNull()
            }
        }

        val decimalNumbers = mutableListOf<Double>()
        val decMatcher = decimalRegex.matcher(text.replace(",", "."))
        while (decMatcher.find()) {
            decMatcher.group(1)?.toDoubleOrNull()?.let { decimalNumbers.add(it) }
        }

        if (decimalNumbers.isNotEmpty()) {
            val sorted = decimalNumbers.sorted()
            if (sorted.size >= 3) {
                detectedRate = sorted[0]
                detectedVolume = sorted[1]
                detectedTotal = sorted[2]
            } else if (sorted.size == 2) {
                detectedVolume = sorted[0]
                detectedTotal = sorted[1]
                if (detectedVolume > 0) {
                    detectedRate = detectedTotal / detectedVolume
                }
            } else {
                detectedTotal = sorted[0]
            }
        }

        val scanType = when {
            isOdometer -> OcrScanType.ODOMETER
            isReceipt -> OcrScanType.RECEIPT
            isDispenser -> OcrScanType.DISPENSER
            else -> if (detectedOdo != null) OcrScanType.ODOMETER else OcrScanType.DISPENSER
        }

        return OcrScanResult(
            scanType = scanType,
            detectedOdometer = detectedOdo,
            detectedVolumeLiters = detectedVolume,
            detectedPricePerLiter = detectedRate,
            detectedTotalPrice = detectedTotal,
            rawText = text
        )
    }
}
