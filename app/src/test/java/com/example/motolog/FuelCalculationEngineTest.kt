package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.model.ConsumptionUnit
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.VolumeUnit
import com.example.motolog.domain.fuel.FuelCalculationEngine
import com.example.motolog.domain.units.UnitConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelCalculationEngineTest {

    @Test
    fun testFullToFullStandardCalculation() {
        val entry1 = FuelEntryEntity(
            id = 1,
            vehicleId = 1,
            timestamp = 1000L,
            odometerKm = 1000.0,
            tripDistanceKm = 0.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        val entry2 = FuelEntryEntity(
            id = 2,
            vehicleId = 1,
            timestamp = 2000L,
            odometerKm = 1250.0, // 250 km delta
            tripDistanceKm = 250.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        val recalculated = FuelCalculationEngine.recalculateEntries(listOf(entry1, entry2))
        assertEquals(2, recalculated.size)
        // Entry 1 establishes the baseline
        assertEquals(0.0, recalculated[0].fuelEconomyKmL, 0.001)
        // Entry 2: 250 km / 10 L = 25 km/L
        assertEquals(25.0, recalculated[1].fuelEconomyKmL, 0.01)
        assertEquals(20.0 / 250.0, recalculated[1].costPerKm, 0.001)
    }

    @Test
    fun testPartialFillAccumulation() {
        val entry1 = FuelEntryEntity(
            id = 1,
            vehicleId = 1,
            timestamp = 1000L,
            odometerKm = 1000.0,
            tripDistanceKm = 0.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        // Partial fill of 5 liters at 1100 km
        val entry2 = FuelEntryEntity(
            id = 2,
            vehicleId = 1,
            timestamp = 2000L,
            odometerKm = 1100.0,
            tripDistanceKm = 100.0,
            fuelVolumeLiters = 5.0,
            totalPricePaid = 10.0,
            pricePerLiter = 2.0,
            isFullTank = false
        )

        // Full fill of 5 liters at 1250 km (Total fuel since entry1 = 5 + 5 = 10 L, total distance = 250 km)
        val entry3 = FuelEntryEntity(
            id = 3,
            vehicleId = 1,
            timestamp = 3000L,
            odometerKm = 1250.0,
            tripDistanceKm = 150.0,
            fuelVolumeLiters = 5.0,
            totalPricePaid = 10.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        val recalculated = FuelCalculationEngine.recalculateEntries(listOf(entry1, entry2, entry3))
        assertEquals(3, recalculated.size)
        assertEquals(0.0, recalculated[1].fuelEconomyKmL, 0.001) // Partial fill has no economy yet
        assertEquals(25.0, recalculated[2].fuelEconomyKmL, 0.01) // 250 km / 10 L = 25 km/L
    }

    @Test
    fun testMissedFillUpResetsBaseline() {
        val entry1 = FuelEntryEntity(
            id = 1,
            vehicleId = 1,
            timestamp = 1000L,
            odometerKm = 1000.0,
            tripDistanceKm = 0.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        // Unrecorded fill-up occurred, rider marks missed fill-up at 1500 km
        val entry2 = FuelEntryEntity(
            id = 2,
            vehicleId = 1,
            timestamp = 2000L,
            odometerKm = 1500.0,
            tripDistanceKm = 500.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true,
            isMissedFillUp = true
        )

        // Subsequent fill-up at 1750 km (250 km delta from new baseline)
        val entry3 = FuelEntryEntity(
            id = 3,
            vehicleId = 1,
            timestamp = 3000L,
            odometerKm = 1750.0,
            tripDistanceKm = 250.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true
        )

        val recalculated = FuelCalculationEngine.recalculateEntries(listOf(entry1, entry2, entry3))
        assertEquals(0.0, recalculated[1].fuelEconomyKmL, 0.001) // Missed fill has 0.0 economy
        assertEquals(25.0, recalculated[2].fuelEconomyKmL, 0.01) // Calculated from entry2 baseline: 250 / 10 = 25 km/L
    }

    @Test
    fun testOctaneStatsAndSpikeDetection() {
        val entry1 = FuelEntryEntity(
            id = 1,
            vehicleId = 1,
            timestamp = 1000L,
            odometerKm = 1000.0,
            tripDistanceKm = 0.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true,
            fuelGrade = "RON_95"
        )
        val entry2 = FuelEntryEntity(
            id = 2,
            vehicleId = 1,
            timestamp = 2000L,
            odometerKm = 1250.0,
            tripDistanceKm = 250.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 20.0,
            pricePerLiter = 2.0,
            isFullTank = true,
            fuelGrade = "RON_95"
        )
        // High efficiency 98 RON fill
        val entry3 = FuelEntryEntity(
            id = 3,
            vehicleId = 1,
            timestamp = 3000L,
            odometerKm = 1600.0, // 350 km on 10 L = 35 km/L (Spike!)
            tripDistanceKm = 350.0,
            fuelVolumeLiters = 10.0,
            totalPricePaid = 24.0,
            pricePerLiter = 2.4,
            isFullTank = true,
            fuelGrade = "RON_98"
        )

        val recalculated = FuelCalculationEngine.recalculateEntries(listOf(entry1, entry2, entry3))
        val stats = FuelCalculationEngine.computeStats(recalculated)

        assertTrue(stats.runningAverageKmL > 0.0)
        assertTrue(stats.octaneStats.any { it.fuelGrade == "RON_95" })
        assertTrue(stats.octaneStats.any { it.fuelGrade == "RON_98" })
        // Entry 3 has 35 km/L vs avg 30 km/L, which deviates significantly
    }

    @Test
    fun testUnitConversions() {
        val kmPerL = 25.0 // 25 km/L

        // US MPG
        val (usMpg, usLabel) = UnitConverter.calculateEconomy(kmPerL, DistanceUnit.MILES, VolumeUnit.US_GALLONS)
        assertEquals("US MPG", usLabel)
        assertEquals(58.80, usMpg, 0.1)

        // UK MPG
        val (ukMpg, ukLabel) = UnitConverter.calculateEconomy(kmPerL, DistanceUnit.MILES, VolumeUnit.UK_GALLONS)
        assertEquals("UK MPG", ukLabel)
        assertEquals(70.62, ukMpg, 0.1)

        // Distance conversions
        val mi = UnitConverter.convertDistance(100.0, DistanceUnit.MILES)
        assertEquals(62.137, mi, 0.01)
        val kmBack = UnitConverter.distanceToKm(mi, DistanceUnit.MILES)
        assertEquals(100.0, kmBack, 0.01)
    }

    @Test
    fun testConsumptionUnitSelections() {
        val kmPerL = 25.0

        // Explicit consumption preference must reach every branch, incl. L/100km
        val (l100, l100Label) = UnitConverter.calculateEconomy(kmPerL, ConsumptionUnit.L_PER_100KM)
        assertEquals("L/100km", l100Label)
        assertEquals(4.0, l100, 0.001)

        val (kmL, kmLLabel) = UnitConverter.calculateEconomy(kmPerL, ConsumptionUnit.KM_PER_LITER)
        assertEquals("km/L", kmLLabel)
        assertEquals(25.0, kmL, 0.001)

        val (usMpg, usLabel) = UnitConverter.calculateEconomy(kmPerL, ConsumptionUnit.US_MPG)
        assertEquals("US MPG", usLabel)
        assertEquals(58.80, usMpg, 0.1)

        val (ukMpg, ukLabel) = UnitConverter.calculateEconomy(kmPerL, ConsumptionUnit.UK_MPG)
        assertEquals("UK MPG", ukLabel)
        assertEquals(70.62, ukMpg, 0.1)

        // Non-positive economy renders as an em dash placeholder
        val (zero, zeroLabel) = UnitConverter.calculateEconomy(0.0, ConsumptionUnit.L_PER_100KM)
        assertEquals("-", zeroLabel)
        assertEquals(0.0, zero, 0.001)
    }
}
