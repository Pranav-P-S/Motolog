package com.example.motolog.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.motolog.R
import com.example.motolog.domain.dates.EpochDays
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.FuelGrade
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.data.vault.LocalMediaVault
import com.example.motolog.domain.fuel.FuelCalculationEngine
import com.example.motolog.domain.ocr.OcrScanResult
import com.example.motolog.domain.ocr.ReceiptScanner
import com.example.motolog.domain.units.UnitConverter
import com.example.motolog.service.SingleShotLocationHelper
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FuelEntryScreen(
    vehicle: VehicleEntity,
    existingEntry: FuelEntryEntity? = null,
    previousOdometerKm: Double = -1.0,
    preferences: AppPreferences,
    onNavigateBack: () -> Unit,
    onSaveEntry: (FuelEntryEntity) -> Unit
) {
    val haptic = LocalHapticManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mediaVault = remember { LocalMediaVault(context) }
    val locationHelper = remember { SingleShotLocationHelper(context) }
    val scanner = remember { ReceiptScanner() }

    // When editing a historical entry, trip deltas derive from the preceding fill-up's
    // odometer, not the vehicle's current odometer.
    val baselineOdometerKm = if (previousOdometerKm >= 0) previousOdometerKm else vehicle.currentOdometerKm

    var isOdometerMode by rememberSaveable { mutableStateOf(true) }
    var logTimestamp by rememberSaveable { mutableStateOf(existingEntry?.timestamp ?: System.currentTimeMillis()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var odometerInput by rememberSaveable {
        val defaultOdo = existingEntry?.odometerKm ?: vehicle.currentOdometerKm
        val converted = UnitConverter.convertDistance(defaultOdo, preferences.distanceUnit)
        mutableStateOf(if (converted > 0) String.format(Locale.US, "%.0f", converted) else "")
    }
    var tripInput by rememberSaveable {
        val defaultTrip = existingEntry?.tripDistanceKm ?: 0.0
        val converted = UnitConverter.convertDistance(defaultTrip, preferences.distanceUnit)
        mutableStateOf(if (converted > 0) String.format(Locale.US, "%.1f", converted) else "")
    }

    var volumeInput by rememberSaveable {
        val defaultVol = existingEntry?.fuelVolumeLiters ?: 0.0
        val converted = UnitConverter.convertVolume(defaultVol, preferences.volumeUnit)
        mutableStateOf(if (converted > 0) String.format(Locale.US, "%.2f", converted) else "")
    }
    var priceInput by rememberSaveable {
        val price = existingEntry?.totalPricePaid ?: 0.0
        mutableStateOf(if (price > 0) String.format(Locale.US, "%.2f", price) else "")
    }

    var isFullTank by rememberSaveable { mutableStateOf(existingEntry?.isFullTank ?: true) }
    var isMissedFillUp by rememberSaveable { mutableStateOf(existingEntry?.isMissedFillUp ?: false) }
    var selectedFuelGrade by rememberSaveable { mutableStateOf(existingEntry?.fuelGrade ?: "RON_95") }
    // Saved too: after Android closes the app in the background, such as while the camera is open, the form
    // comes back before the records have loaded, and saving it would otherwise erase these.
    var stationName by rememberSaveable { mutableStateOf(existingEntry?.stationName ?: "") }
    var latitude by rememberSaveable { mutableStateOf(existingEntry?.latitude) }
    var longitude by rememberSaveable { mutableStateOf(existingEntry?.longitude) }
    var receiptImagePath by rememberSaveable { mutableStateOf(existingEntry?.receiptImagePath) }
    var notes by rememberSaveable { mutableStateOf(existingEntry?.notes ?: "") }

    var isLocating by remember { mutableStateOf(false) }
    var fuelGradeExpanded by remember { mutableStateOf(false) }

    // Validation: an odometer reading and a fuel volume (unless a fill-up was missed) are mandatory
    val odoValue = odometerInput.toDoubleOrNull()
    val volumeValue = volumeInput.toDoubleOrNull()
    val tripValue = tripInput.toDoubleOrNull()
    val odoInvalid = odoValue == null || odoValue <= 0.0
    val volumeInvalid = !isMissedFillUp && (volumeValue == null || volumeValue <= 0.0)
    val tripInvalid = !isOdometerMode && (tripValue == null || tripValue <= 0.0)
    val canSave = !odoInvalid && !volumeInvalid && !tripInvalid

    // Receipt capture + on-device scan. Recognized values are only applied after the
    // rider confirms them on the review dialog.
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var scannedResult by remember { mutableStateOf<OcrScanResult?>(null) }
    var isScanning by remember { mutableStateOf(false) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            haptic.performSuccess()
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        mediaVault.decodeBoundedUpright(it)
                    }
                }
                if (bitmap != null) {
                    val path = withContext(Dispatchers.IO) { mediaVault.saveCompressedReceipt(bitmap) }
                    receiptImagePath = path
                    // OCR the SAME upright bitmap (full-res decode happened
                    // once inside the vault helper).
                    isScanning = true
                    val scan = withContext(Dispatchers.IO) { scanner.scan(bitmap) }
                    isScanning = false
                    bitmap.recycle()

                    val hasValues = scan != null && (
                        scan.detectedOdometer != null || scan.detectedVolumeLiters != null ||
                            scan.detectedTotalPrice != null || scan.detectedPricePerLiter != null
                        )
                    if (hasValues) {
                        scannedResult = scan
                        haptic.performSuccess()
                    }
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            launchReceiptCamera(context) { uri ->
                pendingCameraUri = uri
                takePictureLauncher.launch(uri)
            }
        } else {
            Toast.makeText(context, R.string.toast_camera_denied, Toast.LENGTH_LONG).show()
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                      permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            isLocating = true
            scope.launch {
                val loc = locationHelper.fetchSingleShotLocation()
                isLocating = false
                if (loc != null) {
                    latitude = loc.latitude
                    longitude = loc.longitude
                    loc.stationName?.let { stationName = it }
                    haptic.performSuccess()
                }
            }
        } else {
            Toast.makeText(context, R.string.toast_location_denied, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        topBar = {
            MotoTopBar(
                title = if (existingEntry == null) stringResource(R.string.fuel_title_new) else stringResource(R.string.fuel_title_edit),
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(
                        onClick = {
                            haptic.performClick()
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                launchReceiptCamera(context) { uri ->
                                    pendingCameraUri = uri
                                    takePictureLauncher.launch(uri)
                                }
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = stringResource(R.string.fuel_camera_cd))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Log Date
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { showDatePicker = true }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Event,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(stringResource(R.string.fuel_log_date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                java.text.SimpleDateFormat(preferences.dateFormatPattern, Locale.getDefault())
                                    .format(java.util.Date(logTimestamp)),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                    Text(stringResource(R.string.action_change), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }

            // Odometer vs Trip Distance toggle
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isOdometerMode) stringResource(R.string.fuel_mode_odometer) else stringResource(R.string.fuel_mode_trip),
                            style = MaterialTheme.typography.labelLarge
                        )
                        TextButton(
                            onClick = {
                                haptic.performTick()
                                isOdometerMode = !isOdometerMode
                            },
                            modifier = Modifier.height(48.dp) // Touch target >= 48dp
                        ) {
                            Text(if (isOdometerMode) stringResource(R.string.fuel_switch_trip) else stringResource(R.string.fuel_switch_odometer))
                        }
                    }

                    if (isOdometerMode) {
                        OutlinedTextField(
                            value = odometerInput,
                            onValueChange = {
                                odometerInput = it
                                val odoVal = it.toDoubleOrNull() ?: 0.0
                                val odoKm = UnitConverter.distanceToKm(odoVal, preferences.distanceUnit)
                                val (_, tripKm) = FuelCalculationEngine.computePair(
                                    previousOdo = baselineOdometerKm,
                                    inputOdo = odoKm,
                                    inputTrip = null,
                                    isOdometerMode = true
                                )
                                val tripDisp = UnitConverter.convertDistance(tripKm, preferences.distanceUnit)
                                tripInput = String.format(Locale.US, "%.1f", tripDisp)
                            },
                            label = { Text(stringResource(R.string.fuel_odometer_label, preferences.distanceUnit.symbol)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            isError = odometerInput.isNotBlank() && odoInvalid,
                            supportingText = {
                                if (odoInvalid) Text(stringResource(R.string.fuel_error_odo))
                            }
                        )
                    } else {
                        OutlinedTextField(
                            value = tripInput,
                            onValueChange = {
                                tripInput = it
                                val tripVal = it.toDoubleOrNull() ?: 0.0
                                val tripKm = UnitConverter.distanceToKm(tripVal, preferences.distanceUnit)
                                val (odoKm, _) = FuelCalculationEngine.computePair(
                                    previousOdo = baselineOdometerKm,
                                    inputOdo = null,
                                    inputTrip = tripKm,
                                    isOdometerMode = false
                                )
                                val odoDisp = UnitConverter.convertDistance(odoKm, preferences.distanceUnit)
                                odometerInput = String.format(Locale.US, "%.0f", odoDisp)
                            },
                            label = { Text(stringResource(R.string.fuel_trip_label, preferences.distanceUnit.symbol)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            isError = tripInvalid,
                            supportingText = {
                                if (tripInvalid) Text(stringResource(R.string.fuel_error_trip))
                            }
                        )
                    }
                }
            }

            // Volume & Total Price
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = volumeInput,
                    onValueChange = { volumeInput = it },
                    label = { Text(stringResource(R.string.fuel_volume_label, preferences.volumeUnit.symbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = volumeInvalid,
                    supportingText = {
                        if (volumeInvalid) Text(stringResource(R.string.fuel_error_volume))
                    }
                )
                OutlinedTextField(
                    value = priceInput,
                    onValueChange = { priceInput = it },
                    label = { Text(stringResource(R.string.fuel_price_label, preferences.currencySymbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            // Fuel Grade Dropdown
            ExposedDropdownMenuBox(
                expanded = fuelGradeExpanded,
                onExpandedChange = { fuelGradeExpanded = it }
            ) {
                OutlinedTextField(
                    value = FuelGrade.fromString(selectedFuelGrade).displayName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.fuel_grade_label)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fuelGradeExpanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = fuelGradeExpanded,
                    onDismissRequest = { fuelGradeExpanded = false }
                ) {
                    FuelGrade.entries.forEach { grade ->
                        DropdownMenuItem(
                            text = { Text(grade.displayName) },
                            onClick = {
                                haptic.performTick()
                                selectedFuelGrade = grade.name
                                fuelGradeExpanded = false
                            },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }

            // Toggles: Full Tank & Missed Fill-Up
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.fuel_full_tank), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.fuel_full_tank_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isFullTank,
                            onCheckedChange = {
                                haptic.performTick()
                                isFullTank = it
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.fuel_missed), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.fuel_missed_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isMissedFillUp,
                            onCheckedChange = {
                                haptic.performTick()
                                isMissedFillUp = it
                            }
                        )
                    }
                }
            }

            // Attached receipt / scan progress
            if (isScanning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.fuel_scanning), style = MaterialTheme.typography.bodySmall)
                }
            } else if (receiptImagePath != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.fuel_receipt_attached), style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(
                        onClick = { receiptImagePath = null },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_remove))
                    }
                }
            }

            // Location Tagging (Single-shot GPS)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = stationName,
                    onValueChange = { stationName = it },
                    label = { Text(stringResource(R.string.fuel_station_label)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        haptic.performClick()
                        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (hasFine || hasCoarse) {
                            isLocating = true
                            scope.launch {
                                val loc = locationHelper.fetchSingleShotLocation()
                                isLocating = false
                                if (loc != null) {
                                    latitude = loc.latitude
                                    longitude = loc.longitude
                                    loc.stationName?.let { stationName = it }
                                    haptic.performSuccess()
                                }
                            }
                        } else {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    if (isLocating) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.MyLocation, contentDescription = stringResource(R.string.fuel_gps_cd))
                    }
                }
            }

            // Optional Notes
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.fuel_notes_label)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Save Button
            Button(
                onClick = {
                    val odoKm = UnitConverter.distanceToKm(odoValue ?: 0.0, preferences.distanceUnit)
                    val volLiters = UnitConverter.volumeToLiters(volumeValue ?: 0.0, preferences.volumeUnit)
                    val priceVal = priceInput.toDoubleOrNull() ?: 0.0
                    val rate = if (volLiters > 0) priceVal / volLiters else 0.0
                    val tripKm = UnitConverter.distanceToKm(tripValue ?: 0.0, preferences.distanceUnit)

                    val entry = (existingEntry ?: FuelEntryEntity(
                        vehicleId = vehicle.id,
                        odometerKm = odoKm,
                        tripDistanceKm = tripKm,
                        fuelVolumeLiters = volLiters,
                        totalPricePaid = priceVal,
                        pricePerLiter = rate
                    )).copy(
                        timestamp = logTimestamp,
                        odometerKm = odoKm,
                        tripDistanceKm = tripKm,
                        fuelVolumeLiters = volLiters,
                        totalPricePaid = priceVal,
                        pricePerLiter = rate,
                        isFullTank = isFullTank,
                        isMissedFillUp = isMissedFillUp,
                        fuelGrade = selectedFuelGrade,
                        stationName = stationName.takeIf { it.isNotBlank() },
                        latitude = latitude,
                        longitude = longitude,
                        receiptImagePath = receiptImagePath,
                        notes = notes.takeIf { it.isNotBlank() }
                    )

                    haptic.performSuccess()
                    onSaveEntry(entry)
                },
                enabled = canSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp), // >= 48dp touch target
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    if (existingEntry == null) stringResource(R.string.fuel_save) else stringResource(R.string.fuel_update),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }

    // Scan review: nothing is filled before the rider approves the recognized values
    scannedResult?.let { scan ->
        AlertDialog(
            onDismissRequest = { scannedResult = null },
            title = { Text(stringResource(R.string.ocr_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    scan.detectedOdometer?.let {
                        Text(stringResource(R.string.ocr_row_odometer, formatNumber(it, 0)))
                    }
                    scan.detectedVolumeLiters?.let {
                        Text(stringResource(R.string.ocr_row_volume, formatNumber(it, 2)))
                    }
                    scan.detectedPricePerLiter?.let {
                        Text(stringResource(R.string.ocr_row_rate, formatNumber(it, 3)))
                    }
                    scan.detectedTotalPrice?.let {
                        Text(stringResource(R.string.ocr_row_total, formatNumber(it, 2)))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.ocr_review_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scan.detectedOdometer?.let {
                            odometerInput = String.format(Locale.US, "%.0f", UnitConverter.convertDistance(it, preferences.distanceUnit))
                        }
                        scan.detectedVolumeLiters?.let {
                            volumeInput = String.format(Locale.US, "%.2f", UnitConverter.convertVolume(it, preferences.volumeUnit))
                        }
                        scan.detectedTotalPrice?.let {
                            priceInput = String.format(Locale.US, "%.2f", it)
                        }
                        scannedResult = null
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.action_apply))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { scannedResult = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.action_ignore))
                }
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = EpochDays.toUtcMillis(EpochDays.of(logTimestamp)))
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            logTimestamp = EpochDays.withDay(logTimestamp, EpochDays.fromUtcMillis(millis))
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.height(48.dp)
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.height(48.dp)
                ) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

private fun formatNumber(value: Double, decimals: Int): String =
    String.format(Locale.US, "%.${decimals}f", value)

/**
 * Creates a temp file in the camera cache dir and hands back its shareable content URI.
 */
private fun launchReceiptCamera(
    context: android.content.Context,
    onReady: (Uri) -> Unit
) {
    try {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val tempFile = File.createTempFile("receipt_", ".jpg", dir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
        onReady(uri)
    } catch (t: Throwable) {
        // Camera/file provider unavailable; receipt attach stays optional
    }
}
