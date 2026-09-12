package com.example.motolog

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.model.ExpenseCategory
import com.example.motolog.data.model.PressureUnit
import com.example.motolog.domain.tco.TcoCalculator
import com.example.motolog.domain.units.UnitConverter
import org.junit.Assert.assertEquals
import org.junit.Test

class TcoAndTyreTest {

    @Test
    fun testTcoCostAggregation() {
        val fuelEntries = listOf(
            FuelEntryEntity(
                id = 1,
                vehicleId = 1,
                odometerKm = 1000.0,
                tripDistanceKm = 0.0,
                fuelVolumeLiters = 10.0,
                totalPricePaid = 20.0,
                pricePerLiter = 2.0
            ),
            FuelEntryEntity(
                id = 2,
                vehicleId = 1,
                odometerKm = 1250.0,
                tripDistanceKm = 250.0,
                fuelVolumeLiters = 10.0,
                totalPricePaid = 25.0,
                pricePerLiter = 2.5
            )
        )

        val expenses = listOf(
            TcoExpenseEntity(id = 1, vehicleId = 1, category = ExpenseCategory.INSURANCE.displayName, amount = 300.0),
            TcoExpenseEntity(id = 2, vehicleId = 1, category = ExpenseCategory.ROAD_TAX.displayName, amount = 50.0),
            TcoExpenseEntity(id = 3, vehicleId = 1, category = ExpenseCategory.TOLLS.displayName, amount = 15.0)
        )

        val summary = TcoCalculator.calculateTco(
            fuelEntries = fuelEntries,
            expenses = expenses,
            totalDistanceKm = 1000.0
        )

        // Fuel total: 20 + 25 = 45
        assertEquals(45.0, summary.fuelTotalCost, 0.001)
        // Expenses total: 300 + 50 + 15 = 365
        assertEquals(365.0, summary.totalExpenseCost, 0.001)
        // Grand total: 45 + 365 = 410
        assertEquals(410.0, summary.grandTotalCost, 0.001)
        // Cost per km: 410 / 1000 = 0.41 / km
        assertEquals(0.41, summary.trueCostPerKm, 0.001)
    }

    @Test
    fun testTyrePressureConversions() {
        val frontPsi = 36.0
        val rearPsi = 42.0

        val frontBar = UnitConverter.convertPressure(frontPsi, PressureUnit.BAR)
        val rearBar = UnitConverter.convertPressure(rearPsi, PressureUnit.BAR)

        assertEquals(2.48, frontBar, 0.02)
        assertEquals(2.90, rearBar, 0.02)

        val frontPsiBack = UnitConverter.pressureToPsi(frontBar, PressureUnit.BAR)
        assertEquals(36.0, frontPsiBack, 0.1)
    }
}
