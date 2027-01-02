package com.example.motolog.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.motolog.R
import com.example.motolog.data.db.VehicleDocumentEntity
import com.example.motolog.data.model.DocumentType
import com.example.motolog.data.model.UrgencyStatus
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.dates.EpochDays
import com.example.motolog.domain.documents.DocumentExpiry
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.DateField
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.theme.UrgencyGreen
import com.example.motolog.ui.theme.UrgencyRed
import com.example.motolog.ui.theme.UrgencyYellow

/** Insurance, emissions test and other papers of a vehicle, soonest expiry first. */
@Composable
fun DocumentsCard(
    vehicleId: Long,
    documents: List<VehicleDocumentEntity>,
    preferences: AppPreferences,
    onSave: (VehicleDocumentEntity) -> Unit,
    onDelete: (VehicleDocumentEntity) -> Unit
) {
    val haptic = LocalHapticManager.current
    var showAddDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<VehicleDocumentEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<VehicleDocumentEntity?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(R.string.docs_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        haptic.performClick()
                        showAddDialog = true
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.docs_add_cd))
                }
            }

            if (documents.isEmpty()) {
                Text(
                    stringResource(R.string.docs_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp)
                )
            }

            val today = EpochDays.of()
            documents.forEach { document ->
                DocumentRow(
                    document = document,
                    daysLeft = document.expiryEpochDay - today,
                    preferences = preferences,
                    onClick = {
                        haptic.performClick()
                        editing = document
                    },
                    onDelete = {
                        haptic.performTick()
                        pendingDelete = document
                    }
                )
            }
        }
    }

    if (showAddDialog || editing != null) {
        DocumentDialog(
            existing = editing,
            vehicleId = vehicleId,
            preferences = preferences,
            onDismiss = {
                showAddDialog = false
                editing = null
            },
            onSave = {
                haptic.performSuccess()
                onSave(it)
                showAddDialog = false
                editing = null
            }
        )
    }

    pendingDelete?.let { document ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.docs_delete_title),
            message = stringResource(R.string.docs_delete_message, DocumentType.fromString(document.type).displayName),
            onConfirm = {
                onDelete(document)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun DocumentRow(
    document: VehicleDocumentEntity,
    daysLeft: Long,
    preferences: AppPreferences,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val color = when (DocumentExpiry.urgency(daysLeft)) {
        UrgencyStatus.OVERDUE -> UrgencyRed
        UrgencyStatus.NEAR_SERVICE -> UrgencyYellow
        UrgencyStatus.HEALTHY -> UrgencyGreen
    }
    val date = EpochDays.format(document.expiryEpochDay, preferences.dateFormatPattern)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                DocumentType.fromString(document.type).displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = when {
                    daysLeft < 0 -> stringResource(R.string.docs_expired_on, date)
                    daysLeft == 0L -> stringResource(R.string.docs_expires_today, date)
                    else -> pluralStringResource(R.plurals.docs_valid_until, daysLeft.toInt(), date, daysLeft.toInt())
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!document.number.isNullOrBlank()) {
                Text(
                    document.number,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Default.DeleteOutline,
                contentDescription = stringResource(R.string.docs_delete_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentDialog(
    existing: VehicleDocumentEntity?,
    vehicleId: Long,
    preferences: AppPreferences,
    onDismiss: () -> Unit,
    onSave: (VehicleDocumentEntity) -> Unit
) {
    var type by remember { mutableStateOf(existing?.let { DocumentType.fromString(it.type) } ?: DocumentType.INSURANCE) }
    var expiry by remember { mutableStateOf(existing?.expiryEpochDay ?: (EpochDays.of() + 365)) }
    var number by remember { mutableStateOf(existing?.number ?: "") }
    var typeExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.docs_dialog_add else R.string.docs_dialog_edit)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            ) {
                ExposedDropdownMenuBox(expanded = typeExpanded, onExpandedChange = { typeExpanded = it }) {
                    OutlinedTextField(
                        value = type.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.docs_field_type)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                        DocumentType.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.displayName) },
                                onClick = {
                                    type = option
                                    typeExpanded = false
                                },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }

                DateField(
                    label = stringResource(R.string.docs_field_expiry),
                    epochDay = expiry,
                    dateFormatPattern = preferences.dateFormatPattern,
                    onPick = { expiry = it }
                )

                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text(stringResource(R.string.docs_field_number)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        VehicleDocumentEntity(
                            id = existing?.id ?: 0,
                            vehicleId = existing?.vehicleId ?: vehicleId,
                            type = type.name,
                            expiryEpochDay = expiry,
                            number = number.trim().takeIf { it.isNotEmpty() },
                            // A new date starts its reminders afresh
                            remindedLevel = existing?.remindedLevel?.takeIf { existing.expiryEpochDay == expiry } ?: 0
                        )
                    )
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
