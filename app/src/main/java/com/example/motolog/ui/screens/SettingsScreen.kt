package com.example.motolog.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.motolog.R
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.ConsumptionUnit
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.PressureUnit
import com.example.motolog.data.model.VolumeUnit
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.data.repository.PreferencesRepository
import com.example.motolog.data.vault.DataBackupRestoreManager
import com.example.motolog.data.vault.FullBackupData
import com.example.motolog.domain.export.PdfLedgerExporter
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    currentVehicle: VehicleEntity,
    vehicles: List<VehicleEntity>,
    fuelEntries: List<FuelEntryEntity>,
    maintenanceTasks: List<MaintenanceTaskEntity>,
    preferencesRepository: PreferencesRepository,
    onImportEntries: (List<FuelEntryEntity>) -> Unit,
    onEditVehicle: (Long) -> Unit,
    onDeleteVehicle: (VehicleEntity) -> Unit,
    onCreateFullBackup: suspend (java.io.OutputStream) -> Unit,
    onPreviewRestore: suspend (java.io.InputStream) -> FullBackupData?,
    onRestoreBackup: suspend (FullBackupData, openFile: () -> java.io.InputStream?) -> Boolean,
    onNavigateBack: () -> Unit
) {
    val haptic = LocalHapticManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences by preferencesRepository.preferences.collectAsState()

    var pendingRestore by remember { mutableStateOf<Pair<Uri, FullBackupData>?>(null) }
    var pendingDeleteVehicle by remember { mutableStateOf<VehicleEntity?>(null) }

    // Export PDF launcher via SAF create document
    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        PdfLedgerExporter.generateServiceLedgerPdf(
                            vehicle = currentVehicle,
                            fuelEntries = fuelEntries,
                            maintenanceTasks = maintenanceTasks,
                            outputStream = out
                        )
                    }
                }
                haptic.performSuccess()
                Toast.makeText(context, R.string.toast_pdf_exported, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Export Fuelio CSV launcher
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        DataBackupRestoreManager.exportToFuelioCsv(currentVehicle, fuelEntries, out)
                    }
                }
                haptic.performSuccess()
                Toast.makeText(context, R.string.toast_csv_exported, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Import Fuelio CSV launcher
    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        DataBackupRestoreManager.importFromFuelioCsv(inputStream, currentVehicle.id)
                    }
                }
                if (!imported.isNullOrEmpty()) {
                    // Skip entries already present so re-importing a file never duplicates fill-ups
                    val fresh = DataBackupRestoreManager.deduplicateImported(fuelEntries, imported)
                    val skipped = imported.size - fresh.size
                    if (fresh.isNotEmpty()) {
                        onImportEntries(fresh)
                    }
                    haptic.performSuccess()
                    val message = if (skipped > 0) {
                        context.getString(R.string.toast_import_dedup, fresh.size, skipped)
                    } else {
                        context.getString(R.string.toast_import_ok, fresh.size)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, R.string.toast_import_empty, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Full backup via SAF, with receipt photos and manuals
    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            onCreateFullBackup(out)
                        } ?: error("Cannot open output stream")
                    }.isSuccess
                }
                if (ok) {
                    haptic.performSuccess()
                    Toast.makeText(context, R.string.toast_backup_done, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, R.string.toast_backup_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Restore from a backup, with preview + explicit confirmation
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val preview = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { onPreviewRestore(it) }
                    }.getOrNull()
                }
                if (preview == null) {
                    Toast.makeText(context, R.string.toast_restore_invalid, Toast.LENGTH_LONG).show()
                } else {
                    pendingRestore = uri to preview
                }
            }
        }
    }

    if (pendingRestore != null) {
        val (backupUri, backup) = pendingRestore!!
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text(stringResource(R.string.restore_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.restore_confirm_message,
                        backup.vehicles.size,
                        backup.fuelEntries.size,
                        backup.maintenanceTasks.size,
                        backup.tcoExpenses.size,
                        backup.tyreLogs.size,
                        backup.serviceLogs.size,
                        backup.documents.size
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestore = null
                        scope.launch {
                            val ok = onRestoreBackup(backup) { context.contentResolver.openInputStream(backupUri) }
                            if (ok) haptic.performSuccess()
                            Toast.makeText(
                                context,
                                if (ok) R.string.toast_restore_done else R.string.toast_restore_failed,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.restore_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRestore = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (pendingDeleteVehicle != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.vehicle_delete_title),
            message = stringResource(R.string.vehicle_delete_message, pendingDeleteVehicle!!.make, pendingDeleteVehicle!!.model),
            onConfirm = {
                onDeleteVehicle(pendingDeleteVehicle!!)
                pendingDeleteVehicle = null
            },
            onDismiss = { pendingDeleteVehicle = null }
        )
    }

    Scaffold(
        topBar = {
            MotoTopBar(
                title = stringResource(R.string.settings_title),
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        }
    ) { innerPadding ->
        // Lazy, so that opening the screen only builds the sections in view
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Vehicle Profiles
            item {
                SettingsSection(stringResource(R.string.settings_section_vehicles)) {
                    vehicles.forEach { v ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditVehicle(v.id) }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${v.year} ${v.make} ${v.model}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (v.id == currentVehicle.id) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    stringResource(R.string.vehicle_odo_line, v.currentOdometerKm.toInt()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptic.performClick()
                                    onEditVehicle(v.id)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.vehicle_edit_cd))
                            }
                            IconButton(
                                onClick = {
                                    haptic.performTick()
                                    pendingDeleteVehicle = v
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.vehicle_delete_cd),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Theme & Display
            item {
                SettingsSection(stringResource(R.string.settings_section_theme)) {
                    SettingDropdown(
                        title = stringResource(R.string.setting_theme_title),
                        subtitle = stringResource(R.string.setting_theme_subtitle),
                        currentValue = preferences.themeMode,
                        options = listOf("AMOLED", "DARK", "LIGHT", "SYSTEM")
                    ) { selectedMode ->
                        preferencesRepository.updatePreferences { current -> current.copy(themeMode = selectedMode) }
                    }

                    SettingToggle(
                        title = stringResource(R.string.setting_dynamic_title),
                        subtitle = stringResource(R.string.setting_dynamic_subtitle),
                        checked = preferences.dynamicColor
                    ) { dynEnabled ->
                        preferencesRepository.updatePreferences { current -> current.copy(dynamicColor = dynEnabled) }
                    }
                }
            }

            // Controls & Ergonomics
            item {
                SettingsSection(stringResource(R.string.settings_section_controls)) {
                    SettingToggle(
                        title = stringResource(R.string.setting_haptics_title),
                        subtitle = stringResource(R.string.setting_haptics_subtitle),
                        checked = preferences.hapticsEnabled
                    ) { enabled ->
                        preferencesRepository.updatePreferences { current -> current.copy(hapticsEnabled = enabled) }
                        haptic.isHapticsEnabled = enabled
                    }

                    SettingToggle(
                        title = stringResource(R.string.setting_biometric_title),
                        subtitle = stringResource(R.string.setting_biometric_subtitle),
                        checked = preferences.biometricLockEnabled
                    ) { bioEnabled ->
                        preferencesRepository.updatePreferences { current -> current.copy(biometricLockEnabled = bioEnabled) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_startup_title),
                        subtitle = stringResource(R.string.setting_startup_subtitle),
                        currentValue = preferences.launchScreenOverride,
                        options = listOf("DEFAULT", "FUEL", "MAINTENANCE")
                    ) { screenOverride ->
                        preferencesRepository.updatePreferences { current -> current.copy(launchScreenOverride = screenOverride) }
                    }
                }
            }

            // Units & Localization
            item {
                SettingsSection(stringResource(R.string.settings_section_units)) {
                    SettingDropdown(
                        title = stringResource(R.string.setting_distance_title),
                        subtitle = stringResource(R.string.setting_distance_subtitle),
                        currentValue = preferences.distanceUnit.displayName,
                        options = DistanceUnit.entries.map { it.displayName }
                    ) { selected ->
                        val unit = DistanceUnit.entries.first { it.displayName == selected }
                        preferencesRepository.updatePreferences { current -> current.copy(distanceUnit = unit) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_volume_title),
                        subtitle = stringResource(R.string.setting_volume_subtitle),
                        currentValue = preferences.volumeUnit.displayName,
                        options = VolumeUnit.entries.map { it.displayName }
                    ) { selected ->
                        val unit = VolumeUnit.entries.first { it.displayName == selected }
                        preferencesRepository.updatePreferences { current -> current.copy(volumeUnit = unit) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_consumption_title),
                        subtitle = stringResource(R.string.setting_consumption_subtitle),
                        currentValue = preferences.consumptionUnit.symbol,
                        options = ConsumptionUnit.entries.map { it.symbol }
                    ) { selected ->
                        val unit = ConsumptionUnit.fromString(selected)
                        preferencesRepository.updatePreferences { current -> current.copy(consumptionUnit = unit) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_pressure_title),
                        subtitle = stringResource(R.string.setting_pressure_subtitle),
                        currentValue = preferences.pressureUnit.symbol,
                        options = PressureUnit.entries.map { it.symbol }
                    ) { selected ->
                        val unit = PressureUnit.fromString(selected)
                        preferencesRepository.updatePreferences { current -> current.copy(pressureUnit = unit) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_currency_title),
                        subtitle = stringResource(R.string.setting_currency_subtitle),
                        currentValue = preferences.currencySymbol,
                        options = listOf(
                            "$", "€", "£", "₹", "¥", "A$", "C$", "NZ$", "S$", "HK$", "R$", "Rs ", "৳", "RM ", "Rp ", "₱", "฿", "₫", "₩",
                            "AED ", "SAR ", "CHF ", "kr ", "zł ", "Kč ", "₺", "₪", "₴", "₦", "KSh ", "R "
                        )
                    ) { symbol ->
                        preferencesRepository.updatePreferences { current -> current.copy(currencySymbol = symbol) }
                    }

                    SettingDropdown(
                        title = stringResource(R.string.setting_date_title),
                        subtitle = stringResource(R.string.setting_date_subtitle),
                        currentValue = preferences.dateFormatPattern,
                        options = listOf("dd-MM-yyyy", "yyyy-MM-dd", "MM/dd/yyyy")
                    ) { format ->
                        preferencesRepository.updatePreferences { current -> current.copy(dateFormatPattern = format) }
                    }
                }
            }

            // Data Portability, PDF Ledger & Backup
            item {
                SettingsSection(stringResource(R.string.settings_section_data)) {
                    // Offline Workshop Manual (stored in the internal vault)
                    val manualFile = currentVehicle.manualPdfPath?.let { path -> java.io.File(path) }
                    if (manualFile != null && manualFile.exists()) {
                        OutlinedButton(
                            onClick = {
                                haptic.performClick()
                                try {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        manualFile
                                    )
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "application/pdf")
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                } catch (t: Throwable) {
                                    Toast.makeText(context, R.string.toast_no_pdf_viewer, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Default.MenuBook, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_open_manual))
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            haptic.performClick()
                            exportPdfLauncher.launch("MotoLog_${currentVehicle.make}_${currentVehicle.model}_Ledger.pdf")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp) // >= 48dp touch target
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_export_pdf))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                haptic.performClick()
                                exportCsvLauncher.launch("fuelio_export_${System.currentTimeMillis()}.csv")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Text(stringResource(R.string.action_export_csv))
                        }

                        OutlinedButton(
                            onClick = {
                                haptic.performClick()
                                importCsvLauncher.launch("text/*")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Text(stringResource(R.string.action_import_csv))
                        }
                    }

                    Button(
                        onClick = {
                            haptic.performClick()
                            backupLauncher.launch("motolog_backup_${System.currentTimeMillis()}.zip")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_full_backup))
                    }

                    OutlinedButton(
                        onClick = {
                            haptic.performClick()
                            // ZIP files, and the JSON files of older versions. Some file apps know neither type.
                            restoreLauncher.launch(
                                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "application/json", "text/*")
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_restore_backup))
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
fun SettingToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptic.performTick()
                onCheckedChange(!checked)
            }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = {
                haptic.performTick()
                onCheckedChange(it)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingDropdown(
    title: String,
    subtitle: String,
    currentValue: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    val haptic = LocalHapticManager.current
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        Column(
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
                .clickable { expanded = true }
                .padding(vertical = 4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = currentValue,
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        haptic.performTick()
                        onSelect(option)
                        expanded = false
                    },
                    modifier = Modifier.height(48.dp) // Touch target >= 48dp
                )
            }
        }
    }
}
