package com.example.motolog.domain.tco

import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity

data class TcoSummary(
    val fuelTotalCost: Double,
    val expensesByCategory: Map<String, Double>,
    val totalExpenseCost: Double,
    val grandTotalCost: Double,
    val totalDistanceKm: Double,
    val trueCostPerKm: Double
)

object TcoCalculator {

    fun calculateTco(
        fuelEntries: List<FuelEntryEntity>,
        expenses: List<TcoExpenseEntity>,
        totalDistanceKm: Double
    ): TcoSummary {
        val fuelTotal = fuelEntries.sumOf { it.totalPricePaid }
        val expensesByCategory = expenses.groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
        val totalExpenseCost = expenses.sumOf { it.amount }
        val grandTotal = fuelTotal + totalExpenseCost
        val costKm = if (totalDistanceKm > 0.0) grandTotal / totalDistanceKm else 0.0

        return TcoSummary(
            fuelTotalCost = fuelTotal,
            expensesByCategory = expensesByCategory,
            totalExpenseCost = totalExpenseCost,
            grandTotalCost = grandTotal,
            totalDistanceKm = totalDistanceKm,
            trueCostPerKm = costKm
        )
    }
}
