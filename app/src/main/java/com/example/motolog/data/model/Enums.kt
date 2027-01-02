package com.example.motolog.data.model

enum class FuelGrade(val displayName: String, val octaneRating: Int) {
    RON_91("91 RON", 91),
    RON_95("95 RON", 95),
    RON_98("98 RON", 98),
    E10("E10", 94);

    companion object {
        fun fromString(value: String): FuelGrade {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.displayName.equals(value, ignoreCase = true) }
                ?: RON_95
        }
    }
}

enum class DistanceUnit(val displayName: String, val symbol: String) {
    KILOMETERS("Kilometers", "km"),
    MILES("Miles", "mi");

    companion object {
        fun fromString(value: String): DistanceUnit =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: KILOMETERS
    }
}

enum class VolumeUnit(val displayName: String, val symbol: String) {
    LITERS("Liters", "L"),
    US_GALLONS("US Gallons", "gal US"),
    UK_GALLONS("UK Gallons", "gal UK");

    companion object {
        fun fromString(value: String): VolumeUnit =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: LITERS
    }
}

enum class ConsumptionUnit(val symbol: String) {
    KM_PER_LITER("km/L"),
    L_PER_100KM("L/100km"),
    US_MPG("US MPG"),
    UK_MPG("UK MPG");

    companion object {
        fun fromString(value: String): ConsumptionUnit =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.symbol.equals(value, ignoreCase = true) }
                ?: KM_PER_LITER
    }
}

enum class PressureUnit(val symbol: String) {
    PSI("PSI"),
    BAR("bar");

    companion object {
        fun fromString(value: String): PressureUnit =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.symbol.equals(value, ignoreCase = true) }
                ?: PSI
    }
}

enum class ExpenseCategory(val displayName: String) {
    INSURANCE("Insurance Renewal"),
    ROAD_TAX("Annual Road Tax"),
    TOLLS("Tolls"),
    PARKING("Parking Permit"),
    FINES("Fines"),
    MAINTENANCE("Scheduled Maintenance"),
    PARTS("Consumables & Parts"),
    OTHER("General Expense");

    companion object {
        fun fromString(value: String): ExpenseCategory =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.displayName.equals(value, ignoreCase = true) }
                ?: OTHER
    }
}

/** Papers worth a reminder. Stored by name. */
enum class DocumentType(val displayName: String) {
    INSURANCE("Insurance"),
    EMISSIONS("PUC / Emissions Test"),
    REGISTRATION("Registration"),
    ROAD_TAX("Road Tax"),
    LICENCE("Driving Licence"),
    WARRANTY("Warranty"),
    OTHER("Other Document");

    companion object {
        fun fromString(value: String): DocumentType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: OTHER
    }
}

enum class UrgencyStatus {
    HEALTHY,      // Operational life well within limit
    NEAR_SERVICE, // Nearing service threshold (<= 100km or <= 14 days)
    OVERDUE       // Past service threshold
}
