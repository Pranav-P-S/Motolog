package com.example.motolog.domain.fuel

import kotlin.math.floor
import kotlin.math.log10

object OdometerRolloverHandler {

    /**
     * Calculates the delta distance between two odometer readings, safely handling:
     * 1. Standard increments (current >= previous)
     * 2. Rollovers at ANY odometer width — 5-digit analog clusters (99,950 -> 120)
     *    and 6-digit digital clusters (999,999 -> 250) alike. The cluster capacity
     *    is inferred from the magnitude of the previous reading.
     * 3. Instrument cluster replacement / gauge swap (negative deltas, handled safely without overflow)
     */
    fun calculateDelta(currentOdo: Double, previousOdo: Double, tripOverride: Double? = null): Double {
        if (tripOverride != null && tripOverride > 0.0) {
            return tripOverride
        }

        if (currentOdo >= previousOdo) {
            return currentOdo - previousOdo
        }

        // Rollover detection, width-aware: infer the cluster capacity from the
        // previous reading's digit count (99950 -> 5 digits -> capacity 100000;
        // 999999 -> 6 digits -> capacity 1000000). A rollover means the previous
        // reading sat near capacity and the current reading wrapped to a small
        // value (below 20% of capacity).
        if (previousOdo > 0.0) {
            val capacity = Math.pow(10.0, floor(log10(previousOdo)) + 1.0)
            val wrapThreshold = capacity * 0.8
            if (previousOdo >= wrapThreshold && currentOdo < capacity * 0.2) {
                val delta = (capacity - previousOdo) + currentOdo
                if (delta >= 0.0) {
                    return delta
                }
            }
        }

        // Cluster replacement / gauge swap scenario: negative delta detected.
        // Instead of arithmetic overflow or crash, clamp safely to 0.0 (or treat as new cluster baseline).
        return 0.0
    }
}
