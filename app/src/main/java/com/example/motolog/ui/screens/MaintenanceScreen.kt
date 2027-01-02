package com.example.motolog.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motolog.R
import com.example.motolog.data.db.MaintenanceTaskEntity
import com.example.motolog.data.db.ServiceLogEntity
import com.example.motolog.data.db.VehicleDocumentEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.UrgencyStatus
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.maintenance.MaintenanceScheduler
import com.example.motolog.domain.maintenance.MaintenanceTaskStatus
import com.example.motolog.domain.maintenance.StorageChecklistCodec
import com.example.motolog.domain.maintenance.StoragePrepChecklist
import com.example.motolog.domain.units.UnitConverter
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar
import com.example.motolog.ui.theme.UrgencyGreen
import com.example.motolog.ui.theme.UrgencyRed
import com.example.motolog.ui.theme.UrgencyYellow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MaintenanceScreen(
    vehicle: VehicleEntity,
    tasks: List<MaintenanceTaskEntity>,
    serviceLogs: List<ServiceLogEntity>,
    documents: List<VehicleDocumentEntity>,
    preferences: AppPreferences,
    onSaveDocument: (VehicleDocumentEntity) -> Unit,
    onDeleteDocument: (VehicleDocumentEntity) -> Unit,
    onRecordServiceDone: (MaintenanceTaskEntity) -> Unit,
    onUpdateTask: (MaintenanceTaskEntity) -> Unit,
    onDeleteTask: (MaintenanceTaskEntity) -> Unit,
    onAddTask: (MaintenanceTaskEntity) -> Unit,
    onUpdateStorageChecklist: (String) -> Unit,
    onToggleStorageMode: (Boolean) -> Unit,
    canNavigateBack: Boolean = false,
    onNavigateBack: (() -> Unit)? = null
) {
    val haptic = LocalHapticManager.current
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedTaskForEdit by remember { mutableStateOf<MaintenanceTaskEntity?>(null) }
    var pendingDeleteTask by remember { mutableStateOf<MaintenanceTaskEntity?>(null) }

    // Parse storage checklist from the persisted vehicle JSON
    val storageChecklist = remember(vehicle.storagePrepChecklistJson) {
        StorageChecklistCodec.decode(vehicle.storagePrepChecklistJson)
    }

    fun updateChecklist(transform: (StoragePrepChecklist) -> StoragePrepChecklist) {
        onUpdateStorageChecklist(StorageChecklistCodec.encode(transform(storageChecklist)))
    }

    val evaluatedTasks = remember(tasks, vehicle.currentOdometerKm, vehicle.isStorageMode) {
        tasks.map { task ->
            MaintenanceScheduler.evaluateTask(
                task = task,
                currentOdometerKm = vehicle.currentOdometerKm,
                isStorageMode = vehicle.isStorageMode
            )
        }.sortedWith(compareBy<MaintenanceTaskStatus> {
            when (it.urgency) {
                UrgencyStatus.OVERDUE -> 0
                UrgencyStatus.NEAR_SERVICE -> 1
                UrgencyStatus.HEALTHY -> 2
            }
        }.thenBy { it.remainingDistanceKm })
    }

    val taskTitlesById = remember(tasks) { tasks.associate { it.id to it.title } }
    val historyDateFormat = remember(preferences.dateFormatPattern) {
        SimpleDateFormat(preferences.dateFormatPattern, Locale.getDefault())
    }

    Scaffold(
        topBar = {
            MotoTopBar(
                title = stringResource(R.string.maint_title),
                canNavigateBack = canNavigateBack,
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(
                        onClick = {
                            haptic.performClick()
                            showAddDialog = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.maint_add_cd))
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
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            // Winterization / Seasonal Storage Mode Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (vehicle.isStorageMode) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.AcUnit,
                                    contentDescription = null,
                                    tint = if (vehicle.isStorageMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        stringResource(R.string.maint_storage_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        stringResource(R.string.maint_storage_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = vehicle.isStorageMode,
                                onCheckedChange = {
                                    haptic.performTick()
                                    onToggleStorageMode(it)
                                }
                            )
                        }

                        // Seasonal Storage Prep Checklist
                        AnimatedVisibility(visible = vehicle.isStorageMode) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                Text(
                                    stringResource(R.string.maint_storage_checklist),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )

                                StorageCheckItem(stringResource(R.string.maint_check_fuel_stabilizer), storageChecklist.fuelStabilizer) {
                                    haptic.performTick()
                                    updateChecklist { it.copy(fuelStabilizer = !it.fuelStabilizer) }
                                }
                                StorageCheckItem(stringResource(R.string.maint_check_battery_tender), storageChecklist.batteryTender) {
                                    haptic.performTick()
                                    updateChecklist { it.copy(batteryTender = !it.batteryTender) }
                                }
                                StorageCheckItem(stringResource(R.string.maint_check_tyres), storageChecklist.tyreOverinflation) {
                                    haptic.performTick()
                                    updateChecklist { it.copy(tyreOverinflation = !it.tyreOverinflation) }
                                }
                            }
                        }
                    }
                }
            }

            item {
                DocumentsCard(
                    vehicleId = vehicle.id,
                    documents = documents,
                    preferences = preferences,
                    onSave = onSaveDocument,
                    onDelete = onDeleteDocument
                )
            }

            // Summary of Health
            item {
                val overdueCount = evaluatedTasks.count { it.urgency == UrgencyStatus.OVERDUE }
                val nearCount = evaluatedTasks.count { it.urgency == UrgencyStatus.NEAR_SERVICE }
                val healthyCount = evaluatedTasks.count { it.urgency == UrgencyStatus.HEALTHY }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusChip(stringResource(R.string.maint_chip_overdue, overdueCount), UrgencyRed, Modifier.weight(1f))
                    StatusChip(stringResource(R.string.maint_chip_due_soon, nearCount), UrgencyYellow, Modifier.weight(1f))
                    StatusChip(stringResource(R.string.maint_chip_healthy, healthyCount), UrgencyGreen, Modifier.weight(1f))
                }
            }

            // Task List
            items(evaluatedTasks, key = { it.task.id }, contentType = { "task" }) { taskStatus ->
                MaintenanceTaskCard(
                    status = taskStatus,
                    preferences = preferences,
                    currentOdo = vehicle.currentOdometerKm,
                    isStorageMode = vehicle.isStorageMode,
                    onMarkDone = {
                        haptic.performSuccess()
                        onRecordServiceDone(taskStatus.task)
                    },
                    onEdit = {
                        haptic.performClick()
                        selectedTaskForEdit = taskStatus.task
                    },
                    onDelete = {
                        haptic.performTick()
                        pendingDeleteTask = taskStatus.task
                    }
                )
            }

            // Recent Service History
            if (serviceLogs.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.maint_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                items(serviceLogs.take(20), key = { "log ${it.id}" }, contentType = { "log" }) { log ->
                    ServiceHistoryCard(
                        log = log,
                        taskTitle = taskTitlesById[log.taskId],
                        dateText = historyDateFormat.format(Date(log.timestamp)),
                        preferences = preferences
                    )
                }
            }
        }
    }

    if (pendingDeleteTask != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.maint_delete_title),
            message = stringResource(R.string.maint_delete_message, pendingDeleteTask!!.title),
            onConfirm = {
                onDeleteTask(pendingDeleteTask!!)
                pendingDeleteTask = null
            },
            onDismiss = { pendingDeleteTask = null }
        )
    }

    // Add / Edit Task Dialog
    if (showAddDialog || selectedTaskForEdit != null) {
        val editingTask = selectedTaskForEdit
        TaskEditDialog(
            existing = editingTask,
            vehicleId = vehicle.id,
            currentOdo = vehicle.currentOdometerKm,
            onDismiss = {
                showAddDialog = false
                selectedTaskForEdit = null
            },
            onSave = { task ->
                haptic.performSuccess()
                if (editingTask != null) {
                    onUpdateTask(task)
                } else {
                    onAddTask(task)
                }
                showAddDialog = false
                selectedTaskForEdit = null
            }
        )
    }
}

@Composable
fun StorageCheckItem(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(18.dp),
        color = color.copy(alpha = 0.15f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@Composable
fun MaintenanceTaskCard(
    status: MaintenanceTaskStatus,
    preferences: AppPreferences,
    currentOdo: Double,
    isStorageMode: Boolean,
    onMarkDone: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val haptic = LocalHapticManager.current
    val task = status.task

    val statusColor = when (status.urgency) {
        UrgencyStatus.OVERDUE -> UrgencyRed
        UrgencyStatus.NEAR_SERVICE -> UrgencyYellow
        UrgencyStatus.HEALTHY -> UrgencyGreen
    }

    val statusText = when (status.urgency) {
        UrgencyStatus.OVERDUE -> stringResource(R.string.maint_status_overdue)
        UrgencyStatus.NEAR_SERVICE -> stringResource(R.string.maint_status_soon)
        UrgencyStatus.HEALTHY -> stringResource(R.string.maint_status_ok)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = statusText,
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Part numbers & shop notes
            if (!task.partNumber.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.maint_part, task.partNumber),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (!task.shopNotes.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.maint_notes, task.shopNotes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Remaining Distance & Progress
            val remainingDisplay = UnitConverter.convertDistance(status.remainingDistanceKm, preferences.distanceUnit)
            val intervalDisplay = UnitConverter.convertDistance(task.intervalKm, preferences.distanceUnit)

            LinearProgressIndicator(
                progress = { status.progressPercent.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (status.remainingDistanceKm > 0) {
                        stringResource(R.string.maint_due_in, remainingDisplay.toFloat(), preferences.distanceUnit.symbol)
                    } else {
                        stringResource(R.string.maint_overdue_by, (-remainingDisplay).toFloat(), preferences.distanceUnit.symbol)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = stringResource(R.string.maint_interval, intervalDisplay.toFloat(), preferences.distanceUnit.symbol),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Action: Mark completed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onMarkDone,
                    modifier = Modifier.height(48.dp) // Touch target >= 48dp
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.maint_mark_done))
                }
            }
        }
    }
}

@Composable
fun ServiceHistoryCard(
    log: ServiceLogEntity,
    taskTitle: String?,
    dateText: String,
    preferences: AppPreferences
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = taskTitle ?: stringResource(R.string.maint_history_deleted_task),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val odoDisplay = UnitConverter.convertDistance(log.odometerKm, preferences.distanceUnit)
            Text(
                text = String.format(Locale.US, "%,.0f %s", odoDisplay, preferences.distanceUnit.symbol),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TaskEditDialog(
    existing: MaintenanceTaskEntity?,
    vehicleId: Long,
    currentOdo: Double,
    onDismiss: () -> Unit,
    onSave: (MaintenanceTaskEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var intervalKm by remember { mutableStateOf(existing?.intervalKm?.toInt()?.toString() ?: "5000") }
    var intervalMonths by remember { mutableStateOf(existing?.intervalMonths?.toString() ?: "6") }
    var partNumber by remember { mutableStateOf(existing?.partNumber ?: "") }
    var shopNotes by remember { mutableStateOf(existing?.shopNotes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) stringResource(R.string.maint_dialog_add) else stringResource(R.string.maint_dialog_edit)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.maint_field_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = intervalKm,
                        onValueChange = { intervalKm = it },
                        label = { Text(stringResource(R.string.maint_field_interval_km)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = intervalMonths,
                        onValueChange = { intervalMonths = it },
                        label = { Text(stringResource(R.string.maint_field_interval_months)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = partNumber,
                    onValueChange = { partNumber = it },
                    label = { Text(stringResource(R.string.maint_field_part_number)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = shopNotes,
                    onValueChange = { shopNotes = it },
                    label = { Text(stringResource(R.string.maint_field_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        val task = (existing ?: MaintenanceTaskEntity(
                            vehicleId = vehicleId,
                            title = title.trim(),
                            lastPerformedOdometerKm = currentOdo
                        )).copy(
                            title = title.trim(),
                            intervalKm = intervalKm.toDoubleOrNull() ?: 5000.0,
                            intervalMonths = intervalMonths.toIntOrNull() ?: 6,
                            partNumber = partNumber.takeIf { it.isNotBlank() },
                            shopNotes = shopNotes.takeIf { it.isNotBlank() },
                            isCustom = true
                        )
                        onSave(task)
                    }
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
