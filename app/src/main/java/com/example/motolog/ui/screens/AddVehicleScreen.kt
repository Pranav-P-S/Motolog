package com.example.motolog.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.motolog.R
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar

@Composable
fun AddVehicleScreen(
    canNavigateBack: Boolean,
    onNavigateBack: () -> Unit,
    onSaveVehicle: (VehicleEntity) -> Unit,
    existingVehicle: VehicleEntity? = null
) {
    val haptic = LocalHapticManager.current

    var make by rememberSaveable { mutableStateOf(existingVehicle?.make ?: "") }
    var model by rememberSaveable { mutableStateOf(existingVehicle?.model ?: "") }
    var year by rememberSaveable { mutableStateOf(existingVehicle?.year?.toString() ?: "2023") }
    var tankCapacity by rememberSaveable { mutableStateOf(existingVehicle?.tankCapacityLiters?.toString() ?: "14.0") }
    var reserveVolume by rememberSaveable { mutableStateOf(existingVehicle?.usableReserveVolumeLiters?.toString() ?: "2.7") }
    var frontTyrePsi by rememberSaveable { mutableStateOf(existingVehicle?.frontTyrePressurePsi?.toInt()?.toString() ?: "36") }
    var rearTyrePsi by rememberSaveable { mutableStateOf(existingVehicle?.rearTyrePressurePsi?.toInt()?.toString() ?: "42") }
    var initialOdo by rememberSaveable {
        val odo = existingVehicle?.currentOdometerKm
        mutableStateOf(if (odo != null && odo > 0) odo.toInt().toString() else "0")
    }
    var manualPdfUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var manualPdfName by rememberSaveable { mutableStateOf<String?>(null) }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            manualPdfUri = uri
            manualPdfName = uri.lastPathSegment ?: "Service_Manual.pdf"
            haptic.performTick()
        }
    }

    Scaffold(
        topBar = {
            MotoTopBar(
                title = when {
                    existingVehicle != null -> stringResource(R.string.vehicle_title_edit)
                    canNavigateBack -> stringResource(R.string.vehicle_title_add)
                    else -> stringResource(R.string.vehicle_title_welcome)
                },
                canNavigateBack = canNavigateBack,
                onNavigateBack = onNavigateBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!canNavigateBack) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.TwoWheeler,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.vehicle_welcome_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Text(stringResource(R.string.vehicle_details_header), style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = make,
                onValueChange = { make = it },
                label = { Text(stringResource(R.string.vehicle_field_make)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text(stringResource(R.string.vehicle_field_model)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it },
                    label = { Text(stringResource(R.string.vehicle_field_year)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = initialOdo,
                    onValueChange = { initialOdo = it },
                    label = { Text(stringResource(R.string.vehicle_field_odometer)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Text(stringResource(R.string.vehicle_tank_header), style = MaterialTheme.typography.titleMedium)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = tankCapacity,
                    onValueChange = { tankCapacity = it },
                    label = { Text(stringResource(R.string.vehicle_field_tank)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = reserveVolume,
                    onValueChange = { reserveVolume = it },
                    label = { Text(stringResource(R.string.vehicle_field_reserve)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Text(stringResource(R.string.vehicle_pressure_header), style = MaterialTheme.typography.titleMedium)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = frontTyrePsi,
                    onValueChange = { frontTyrePsi = it },
                    label = { Text(stringResource(R.string.vehicle_field_front_psi)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = rearTyrePsi,
                    onValueChange = { rearTyrePsi = it },
                    label = { Text(stringResource(R.string.vehicle_field_rear_psi)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Text(stringResource(R.string.vehicle_manual_header), style = MaterialTheme.typography.titleMedium)

            OutlinedButton(
                onClick = {
                    haptic.performClick()
                    pdfPickerLauncher.launch("application/pdf")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp) // >= 48dp touch target
            ) {
                Icon(Icons.Default.AttachFile, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        manualPdfName != null -> manualPdfName!!
                        existingVehicle?.manualPdfPath != null -> stringResource(R.string.vehicle_manual_attached)
                        else -> stringResource(R.string.vehicle_manual_pick)
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (make.isNotBlank() && model.isNotBlank()) {
                        haptic.performSuccess()
                        val vehicle = (existingVehicle ?: VehicleEntity(
                            make = make.trim(),
                            model = model.trim(),
                            year = 2023,
                            tankCapacityLiters = 14.0,
                            usableReserveVolumeLiters = 2.7
                        )).copy(
                            make = make.trim(),
                            model = model.trim(),
                            year = (year.toIntOrNull() ?: 2023).coerceIn(1900, 2100),
                            tankCapacityLiters = tankCapacity.toDoubleOrNull() ?: 14.0,
                            usableReserveVolumeLiters = reserveVolume.toDoubleOrNull() ?: 2.7,
                            frontTyrePressurePsi = frontTyrePsi.toDoubleOrNull() ?: 36.0,
                            rearTyrePressurePsi = rearTyrePsi.toDoubleOrNull() ?: 42.0,
                            currentOdometerKm = initialOdo.toDoubleOrNull() ?: 0.0,
                            // A newly picked PDF arrives as a temporary content URI; the
                            // caller persists it into the vault. Otherwise keep the
                            // existing stored copy.
                            manualPdfPath = manualPdfUri?.toString() ?: existingVehicle?.manualPdfPath
                        )
                        onSaveVehicle(vehicle)
                    }
                },
                enabled = make.isNotBlank() && model.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp), // >= 48dp touch target
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    if (existingVehicle == null) stringResource(R.string.vehicle_save_new) else stringResource(R.string.vehicle_save_edit),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}
