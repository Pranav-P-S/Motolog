package com.example.motolog.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motolog.R
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.ConsumptionUnit
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.FuelGrade
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.fuel.FuelCalculationEngine
import com.example.motolog.domain.fuel.FuelStatsSummary
import com.example.motolog.domain.units.UnitConverter
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.theme.NeonGreen
import com.example.motolog.ui.theme.UrgencyRed
import com.example.motolog.ui.theme.UrgencyYellow
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    vehicle: VehicleEntity,
    fuelEntries: List<FuelEntryEntity>,
    preferences: AppPreferences,
    onAddFuelClick: () -> Unit,
    onEntryClick: (FuelEntryEntity) -> Unit,
    onDeleteEntry: (FuelEntryEntity) -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchVehicle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticManager.current
    val stats = remember(fuelEntries) { FuelCalculationEngine.computeStats(fuelEntries) }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Destructive action guard: never drop a logged fill-up on a stray tap
    var pendingDeleteEntry by remember { mutableStateOf<FuelEntryEntity?>(null) }

    if (pendingDeleteEntry != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dash_delete_title),
            message = stringResource(R.string.dash_delete_message),
            onConfirm = {
                onDeleteEntry(pendingDeleteEntry!!)
                pendingDeleteEntry = null
            },
            onDismiss = { pendingDeleteEntry = null }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(modifier = Modifier.clickable { onSwitchVehicle() }) {
                        Text(
                            text = "${vehicle.year} ${vehicle.make} ${vehicle.model}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.dash_switch_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            haptic.performClick()
                            onOpenSettings()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.dash_settings_cd))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    haptic.performClick()
                    onAddFuelClick()
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
                modifier = Modifier
                    .size(64.dp) // Large touch target for riding gloves
            ) {
                Icon(Icons.Default.LocalGasStation, contentDescription = stringResource(R.string.dash_log_fuel_cd), modifier = Modifier.size(32.dp))
            }
        }
    ) { innerPadding ->
        if (isLandscape) {
            // Dedicated Handlebar Landscape Layout: Two columns, zero clipped metrics or graph axes
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left Column: Key Metrics, Trend & Octane Stats
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TopMetricsCard(vehicle = vehicle, stats = stats, preferences = preferences)
                    EfficiencyTrendCard(entries = fuelEntries, preferences = preferences)
                    OctaneAnalyticsCard(stats = stats, preferences = preferences)
                }

                // Right Column: Recent Fuel Logs List
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Text(
                        text = stringResource(R.string.dash_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    FuelEntriesList(
                        entries = fuelEntries,
                        anomalousIds = stats.anomalousEntries,
                        preferences = preferences,
                        onEntryClick = onEntryClick,
                        onDeleteEntry = { pendingDeleteEntry = it }
                    )
                }
            }
        } else {
            // Standard Portrait Ergonomic Layout
            val sortedFeed = remember(fuelEntries) { fuelEntries.sortedByDescending { it.timestamp } }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                item {
                    TopMetricsCard(vehicle = vehicle, stats = stats, preferences = preferences)
                }

                item {
                    EfficiencyTrendCard(entries = fuelEntries, preferences = preferences)
                }

                item {
                    OctaneAnalyticsCard(stats = stats, preferences = preferences)
                }

                item {
                    Text(
                        text = stringResource(R.string.dash_recent_logs),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                if (fuelEntries.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Default.AddRoad,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(stringResource(R.string.dash_empty_title), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(R.string.dash_empty_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(sortedFeed, key = { it.id }) { entry ->
                        FuelEntryCard(
                            entry = entry,
                            isAnomalous = stats.anomalousEntries.contains(entry.id),
                            preferences = preferences,
                            onClick = { onEntryClick(entry) },
                            onDelete = { pendingDeleteEntry = entry }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TopMetricsCard(
    vehicle: VehicleEntity,
    stats: FuelStatsSummary,
    preferences: AppPreferences
) {
    val (econValue, econLabel) = remember(stats.runningAverageKmL, preferences.consumptionUnit) {
        UnitConverter.calculateEconomy(stats.runningAverageKmL, preferences.consumptionUnit)
    }

    val displayOdo = remember(vehicle.currentOdometerKm, preferences.distanceUnit) {
        val odo = UnitConverter.convertDistance(vehicle.currentOdometerKm, preferences.distanceUnit)
        String.format(Locale.US, "%,.0f %s", odo, preferences.distanceUnit.symbol)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(stringResource(R.string.dash_metric_odometer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = displayOdo,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.dash_metric_efficiency), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = if (stats.runningAverageKmL > 0) String.format(Locale.US, "%.1f %s", econValue, econLabel) else "--",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonGreen
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(stringResource(R.string.dash_metric_spent), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = String.format(Locale.US, "%s%.2f", preferences.currencySymbol, stats.totalCost),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Column {
                    Text(stringResource(R.string.dash_metric_cost_distance), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val costPerUnit = if (preferences.distanceUnit == DistanceUnit.MILES) {
                        stats.runningAverageCostPerKm * UnitConverter.MILES_TO_KM
                    } else stats.runningAverageCostPerKm
                    Text(
                        text = String.format(Locale.US, "%s%.2f / %s", preferences.currencySymbol, costPerUnit, preferences.distanceUnit.symbol),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.dash_metric_fuel), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val vol = UnitConverter.convertVolume(stats.totalFuelLiters, preferences.volumeUnit)
                    Text(
                        text = String.format(Locale.US, "%.1f %s", vol, preferences.volumeUnit.symbol),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Lightweight sparkline of full-tank fuel economy across the logged history.
 * Drawn with Canvas so no charting dependency enters the APK.
 */
@Composable
fun EfficiencyTrendCard(
    entries: List<FuelEntryEntity>,
    preferences: AppPreferences
) {
    val trend = remember(entries.idHash(), preferences.consumptionUnit) {
        entries.filter { it.fuelEconomyKmL > 0.0 }
            .sortedBy { it.timestamp }
            .map { UnitConverter.calculateEconomy(it.fuelEconomyKmL, preferences.consumptionUnit).first }
    }
    if (trend.size < 2) return

    // L/100km reads inverted: lower values are better
    val inverted = preferences.consumptionUnit == ConsumptionUnit.L_PER_100KM
    val minValue = trend.min()
    val maxValue = trend.max()
    val range = (maxValue - minValue).takeIf { it > 0.0 } ?: 1.0
    val bestValue = if (inverted) minValue else maxValue
    val worstValue = if (inverted) maxValue else minValue
    val avgValue = trend.average()
    val latestValue = trend.last()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.dash_trend_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(Locale.US, "%.1f %s", latestValue, preferences.consumptionUnit.symbol),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = NeonGreen
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val lineColor = NeonGreen
            val extremumColor = MaterialTheme.colorScheme.primary

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
            ) {
                if (trend.isEmpty()) return@Canvas
                val verticalMargin = 6.dp.toPx()
                val usableHeight = size.height - verticalMargin * 2
                val stepX = if (trend.size > 1) size.width / (trend.size - 1) else size.width

                val points = trend.mapIndexed { index, value ->
                    val x = index * stepX
                    val y = verticalMargin + usableHeight * (1f - ((value - minValue) / range).toFloat())
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )

                points.forEachIndexed { index, center ->
                    val isExtremum = trend[index] == bestValue || trend[index] == worstValue
                    drawCircle(
                        color = if (isExtremum) extremumColor else lineColor,
                        radius = if (isExtremum) 5.dp.toPx() else 3.dp.toPx(),
                        center = center
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.dash_trend_worst, worstValue.toFloat(), preferences.consumptionUnit.symbol),
                    style = MaterialTheme.typography.labelSmall,
                    color = UrgencyRed
                )
                Text(
                    text = stringResource(R.string.dash_trend_avg, avgValue.toFloat()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.dash_trend_best, bestValue.toFloat(), preferences.consumptionUnit.symbol),
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonGreen
                )
            }
        }
    }
}

/**
 * Stable key over entry ids so the sparkline only recomputes when the ledger changes.
 */
private fun List<FuelEntryEntity>.idHash(): Long = fold(0L) { acc, e -> acc * 31 + e.id }

@Composable
fun OctaneAnalyticsCard(
    stats: FuelStatsSummary,
    preferences: AppPreferences
) {
    if (stats.octaneStats.isEmpty()) return

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.dash_octane_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            stats.octaneStats.forEach { octane ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(NeonGreen)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = FuelGrade.fromString(octane.fuelGrade).displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.dash_octane_fills, octane.sampleCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val (econVal, econUnit) = UnitConverter.calculateEconomy(
                        octane.averageKmL,
                        preferences.consumptionUnit
                    )

                    Text(
                        text = if (octane.averageKmL > 0) String.format(Locale.US, "%.1f %s", econVal, econUnit) else "--",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun FuelEntryCard(
    entry: FuelEntryEntity,
    isAnomalous: Boolean,
    preferences: AppPreferences,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val haptic = LocalHapticManager.current
    val dateFormat = remember(preferences.dateFormatPattern) {
        SimpleDateFormat(preferences.dateFormatPattern, Locale.getDefault())
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptic.performClick()
                onClick()
            },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = dateFormat.format(Date(entry.timestamp)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (entry.isMissedFillUp) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Badge(containerColor = UrgencyYellow) {
                            Text(stringResource(R.string.badge_missed), color = Color.Black, fontSize = 10.sp)
                        }
                    }
                    if (!entry.isFullTank) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Badge(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(stringResource(R.string.badge_partial), fontSize = 10.sp)
                        }
                    }
                    if (isAnomalous) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Badge(containerColor = UrgencyRed) {
                            Text(stringResource(R.string.badge_spike), color = Color.White, fontSize = 10.sp)
                        }
                    }
                }

                IconButton(
                    onClick = {
                        haptic.performTick()
                        onDelete()
                    },
                    modifier = Modifier.size(48.dp) // Touch target >= 48dp
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.dash_delete_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val odoDisplay = UnitConverter.convertDistance(entry.odometerKm, preferences.distanceUnit)
                val tripDisplay = UnitConverter.convertDistance(entry.tripDistanceKm, preferences.distanceUnit)
                Text(
                    text = String.format(Locale.US, "%,.0f %s (+%,.1f %s)", odoDisplay, preferences.distanceUnit.symbol, tripDisplay, preferences.distanceUnit.symbol),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val (econVal, econUnit) = UnitConverter.calculateEconomy(
                    entry.fuelEconomyKmL,
                    preferences.consumptionUnit
                )
                Text(
                    text = if (entry.fuelEconomyKmL > 0) String.format(Locale.US, "%.1f %s", econVal, econUnit) else "--",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isAnomalous) UrgencyRed else NeonGreen
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val vol = UnitConverter.convertVolume(entry.fuelVolumeLiters, preferences.volumeUnit)
                Text(
                    text = String.format(Locale.US, "%.2f %s • %s", vol, preferences.volumeUnit.symbol, FuelGrade.fromString(entry.fuelGrade).displayName),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = String.format(Locale.US, "%s%.2f", preferences.currencySymbol, entry.totalPricePaid),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!entry.stationName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Place,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = entry.stationName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun FuelEntriesList(
    entries: List<FuelEntryEntity>,
    anomalousIds: Set<Long>,
    preferences: AppPreferences,
    onEntryClick: (FuelEntryEntity) -> Unit,
    onDeleteEntry: (FuelEntryEntity) -> Unit
) {
    val sortedEntries = remember(entries) { entries.sortedByDescending { it.timestamp } }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(sortedEntries, key = { it.id }) { entry ->
            FuelEntryCard(
                entry = entry,
                isAnomalous = anomalousIds.contains(entry.id),
                preferences = preferences,
                onClick = { onEntryClick(entry) },
                onDelete = { onDeleteEntry(entry) }
            )
        }
    }
}
