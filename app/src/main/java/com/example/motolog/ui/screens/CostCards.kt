package com.example.motolog.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motolog.R
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.tco.CostHistory
import com.example.motolog.domain.tco.CostInterval
import com.example.motolog.domain.tco.VehicleFigures
import com.example.motolog.domain.units.UnitConverter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Told apart by colour-blind readers too, on dark and on light cards.
private val FuelDark = Color(0xFF00B85F)
private val OtherDark = Color(0xFF3987E5)
private val FuelLight = Color(0xFF008F4F)
private val OtherLight = Color(0xFF2A78D6)

private val ChartHeight = 120.dp

/** Bars of fuel and other costs per month or year. Tapping one shows its figures. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CostHistoryCard(
    fuelEntries: List<FuelEntryEntity>,
    expenses: List<TcoExpenseEntity>,
    preferences: AppPreferences
) {
    var interval by rememberSaveable { mutableStateOf(CostInterval.MONTH) } // survives scrolling out of view
    val periods = remember(fuelEntries, expenses, interval) { CostHistory.of(fuelEntries, expenses, interval) }
    var selected by remember(periods) { mutableIntStateOf(periods.lastIndex) }
    if (fuelEntries.isEmpty() && expenses.isEmpty()) return

    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val fuelColor = if (isLight) FuelLight else FuelDark
    val otherColor = if (isLight) OtherLight else OtherDark

    fun money(amount: Double) = String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, amount)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.cost_history_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CostInterval.entries.forEach { option ->
                        FilterChip(
                            selected = interval == option,
                            onClick = { interval = option },
                            label = {
                                Text(stringResource(if (option == CostInterval.MONTH) R.string.cost_monthly else R.string.cost_yearly))
                            }
                        )
                    }
                }
            }

            val period = periods.getOrNull(selected)
            if (period == null) {
                Text(
                    stringResource(R.string.cost_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            val isMonthly = interval == CostInterval.MONTH
            val fullName = remember(isMonthly) { SimpleDateFormat(if (isMonthly) "MMMM yyyy" else "yyyy", Locale.getDefault()) }
            val shortName = remember(isMonthly) { SimpleDateFormat(if (isMonthly) "MMM" else "yyyy", Locale.getDefault()) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(fullName.format(Date(period.start)), style = MaterialTheme.typography.titleMedium)
                Text(money(period.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendItem(fuelColor, stringResource(R.string.cost_legend_fuel, money(period.fuel)))
                LegendItem(otherColor, stringResource(R.string.cost_legend_other, money(period.other)))
            }
            Spacer(modifier = Modifier.height(12.dp))

            val highest = periods.maxOf { it.total }
            Row(modifier = Modifier.fillMaxWidth()) {
                periods.forEachIndexed { index, item ->
                    val description = "${fullName.format(Date(item.start))}: ${money(item.total)}"
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (index == selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                            .selectable(selected = index == selected, role = Role.Tab) { selected = index }
                            .semantics(mergeDescendants = true) { contentDescription = description }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Column(
                            modifier = Modifier.height(ChartHeight).width(16.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)
                        ) {
                            val tops = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                            fun height(amount: Double) = ((ChartHeight - 2.dp) * (amount / highest).toFloat()).coerceAtLeast(2.dp)
                            if (item.other > 0) {
                                Box(Modifier.fillMaxWidth().height(height(item.other)).background(otherColor, tops))
                            }
                            if (item.fuel > 0) {
                                Box(
                                    Modifier.fillMaxWidth().height(height(item.fuel))
                                        .background(fuelColor, if (item.other > 0) RoundedCornerShape(0.dp) else tops)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            shortName.format(Date(item.start)),
                            fontSize = 10.sp,
                            maxLines = 1,
                            fontWeight = if (index == selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (index == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // The current period is still running, so it would pull the average down.
            val finished = periods.dropLast(1)
            if (finished.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(
                        if (isMonthly) R.string.cost_average_month else R.string.cost_average_year,
                        money(finished.sumOf { it.total } / finished.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The garage side by side. Pointless, and so not shown, for a single vehicle. */
@Composable
fun VehicleComparisonCard(figures: List<VehicleFigures>, preferences: AppPreferences) {
    if (figures.size < 2) return

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.compare_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            figures.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${item.vehicle.make} ${item.vehicle.model}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, item.totalCost),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val unit = preferences.distanceUnit
                        val (economy, economyUnit) = UnitConverter.calculateEconomy(item.averageKmL, preferences.consumptionUnit)
                        val perDistance = if (unit == DistanceUnit.MILES) item.costPerKm * UnitConverter.MILES_TO_KM else item.costPerKm
                        Figure(String.format(Locale.US, "%,.0f %s", UnitConverter.convertDistance(item.distanceKm, unit), unit.symbol))
                        Figure(if (item.averageKmL > 0) String.format(Locale.US, "%.1f %s", economy, economyUnit) else "--")
                        Figure(
                            if (item.costPerKm > 0) String.format(Locale.US, "%s%.2f / %s", preferences.currencySymbol, perDistance, unit.symbol)
                            else "--"
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.compare_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Figure(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
