package com.example.motolog.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.motolog.R
import com.example.motolog.data.db.TyrePressureLogEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.PressureUnit
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.units.UnitConverter
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun TyrePressureScreen(
    vehicle: VehicleEntity,
    logs: List<TyrePressureLogEntity>,
    preferences: AppPreferences,
    onSaveLog: (TyrePressureLogEntity) -> Unit,
    onDeleteLog: (TyrePressureLogEntity) -> Unit,
    onPressureUnitChange: (PressureUnit) -> Unit = {},
    onNavigateBack: () -> Unit
) {
    val haptic = LocalHapticManager.current
    val pressureUnit = preferences.pressureUnit
    var pendingDeleteLog by remember { mutableStateOf<TyrePressureLogEntity?>(null) }

    var frontInput by remember(vehicle.frontTyrePressurePsi, pressureUnit) {
        mutableStateOf(
            String.format(
                Locale.US,
                if (pressureUnit == PressureUnit.BAR) "%.2f" else "%.0f",
                UnitConverter.convertPressure(vehicle.frontTyrePressurePsi, pressureUnit)
            )
        )
    }
    var rearInput by remember(vehicle.rearTyrePressurePsi, pressureUnit) {
        mutableStateOf(
            String.format(
                Locale.US,
                if (pressureUnit == PressureUnit.BAR) "%.2f" else "%.0f",
                UnitConverter.convertPressure(vehicle.rearTyrePressurePsi, pressureUnit)
            )
        )
    }
    var odoInput by remember(vehicle.currentOdometerKm, preferences.distanceUnit) {
        val disp = UnitConverter.convertDistance(vehicle.currentOdometerKm, preferences.distanceUnit)
        mutableStateOf(String.format(Locale.US, "%.0f", disp))
    }

    val newestFirst = remember(logs) { logs.sortedByDescending { it.timestamp } }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            MotoTopBar(
                title = stringResource(R.string.tyre_title),
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                actions = {
                    TextButton(
                        onClick = {
                            haptic.performTick()
                            onPressureUnitChange(
                                if (pressureUnit == PressureUnit.PSI) PressureUnit.BAR else PressureUnit.PSI
                            )
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.tyre_unit_toggle, pressureUnit.symbol))
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            // Quick Logging Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            stringResource(R.string.tyre_quick_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            stringResource(
                                R.string.tyre_recommended,
                                vehicle.frontTyrePressurePsi.toInt(),
                                vehicle.rearTyrePressurePsi.toInt()
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = frontInput,
                                onValueChange = { frontInput = it },
                                label = { Text(stringResource(R.string.tyre_front_label, pressureUnit.symbol)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = rearInput,
                                onValueChange = { rearInput = it },
                                label = { Text(stringResource(R.string.tyre_rear_label, pressureUnit.symbol)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedTextField(
                            value = odoInput,
                            onValueChange = { odoInput = it },
                            label = { Text(stringResource(R.string.tyre_mileage_label, preferences.distanceUnit.symbol)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = {
                                val frontRaw = frontInput.toDoubleOrNull() ?: 36.0
                                val rearRaw = rearInput.toDoubleOrNull() ?: 42.0
                                val frontPsi = if (pressureUnit == PressureUnit.BAR) UnitConverter.pressureToPsi(frontRaw, PressureUnit.BAR) else frontRaw
                                val rearPsi = if (pressureUnit == PressureUnit.BAR) UnitConverter.pressureToPsi(rearRaw, PressureUnit.BAR) else rearRaw
                                val odoDisp = odoInput.toDoubleOrNull() ?: 0.0
                                val odo = UnitConverter.distanceToKm(odoDisp, preferences.distanceUnit)

                                val log = TyrePressureLogEntity(
                                    vehicleId = vehicle.id,
                                    odometerKm = odo,
                                    frontPressurePsi = frontPsi,
                                    rearPressurePsi = rearPsi
                                )
                                haptic.performSuccess()
                                onSaveLog(log)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.tyre_log_action))
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.tyre_history_header),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (logs.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.tyre_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(newestFirst, key = { it.id }, contentType = { "log" }) { log ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val frontDisp = UnitConverter.convertPressure(log.frontPressurePsi, pressureUnit)
                                val rearDisp = UnitConverter.convertPressure(log.rearPressurePsi, pressureUnit)
                                Text(
                                    text = stringResource(
                                        R.string.tyre_history_row,
                                        frontDisp.toFloat(), pressureUnit.symbol,
                                        rearDisp.toFloat(), pressureUnit.symbol
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                val odoDisp = UnitConverter.convertDistance(log.odometerKm, preferences.distanceUnit)
                                Text(
                                    text = stringResource(
                                        R.string.tyre_history_meta,
                                        dateFormat.format(Date(log.timestamp)),
                                        String.format(Locale.US, "%,.0f", odoDisp),
                                        preferences.distanceUnit.symbol
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = {
                                    haptic.performTick()
                                    pendingDeleteLog = log
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingDeleteLog != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.tyre_delete_title),
            message = stringResource(R.string.tyre_delete_message),
            onConfirm = {
                onDeleteLog(pendingDeleteLog!!)
                pendingDeleteLog = null
            },
            onDismiss = { pendingDeleteLog = null }
        )
    }
}
