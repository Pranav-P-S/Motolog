package com.example.motolog.domain.fuel

object OdometerRolloverHandler {
    private const val ANALOG_ROLLOVER_LIMIT = 100000.0 // 5-digit analog rollover (99,999 -> 0)

    /**
     * Calculates the delta distance between two odometer readings, safely handling:
     * 1. Standard increments (current >= previous)
     * 2. 5-digit analog rollovers (e.g. 99,950 km -> 120 km)
     * 3. Instrument cluster replacement / gauge swap (negative deltas, handled safely without overflow)
     */
    fun calculateDelta(currentOdo: Double, previousOdo: Double, tripOverride: Double? = null): Double {
        if (tripOverride != null && tripOverride > 0.0) {
            return tripOverride
        }

        if (currentOdo >= previousOdo) {
            return currentOdo - previousOdo
        }

        // Check for 5-digit analog rollover: previous was high (> 80,000) and current is low (< 20,000)
        if (previousOdo > 80000.0 && currentOdo < 20000.0) {
            val delta = (ANALOG_ROLLOVER_LIMIT - previousOdo) + currentOdo
            if (delta >= 0.0) {
                return delta
            }
        }

        // Cluster replacement / gauge swap scenario: negative delta detected.
        // Instead of arithmetic overflow or crash, clamp safely to 0.0 (or treat as new cluster baseline).
        return 0.0
    }
}
