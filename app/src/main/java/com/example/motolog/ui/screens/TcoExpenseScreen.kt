package com.example.motolog.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.TcoExpenseEntity
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.model.DistanceUnit
import com.example.motolog.data.model.ExpenseCategory
import com.example.motolog.data.repository.AppPreferences
import com.example.motolog.domain.dates.EpochDays
import com.example.motolog.domain.tco.TcoCalculator
import com.example.motolog.domain.tco.VehicleFigures
import com.example.motolog.domain.units.UnitConverter
import com.example.motolog.ui.components.ConfirmDeleteDialog
import com.example.motolog.ui.components.DateField
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.components.MotoTopBar
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun TcoExpenseScreen(
    vehicle: VehicleEntity,
    expenses: List<TcoExpenseEntity>,
    fuelEntries: List<FuelEntryEntity>,
    allVehicles: List<VehicleFigures>,
    preferences: AppPreferences,
    onAddExpense: (TcoExpenseEntity) -> Unit,
    onDeleteExpense: (TcoExpenseEntity) -> Unit,
    onNavigateBack: () -> Unit
) {
    val haptic = LocalHapticManager.current
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDeleteExpense by remember { mutableStateOf<TcoExpenseEntity?>(null) }

    val newestFirst = remember(expenses) { expenses.sortedByDescending { it.timestamp } }

    // Cost per km is only meaningful over the distance actually logged in the ledger,
    // not the vehicle's lifetime odometer reading.
    val tcoSummary = remember(fuelEntries, expenses) {
        TcoCalculator.calculateTco(fuelEntries, expenses, fuelEntries.sumOf { it.tripDistanceKm })
    }
    // True cost is computed per km; convert for display when the rider uses miles
    val trueCostPerDisplayUnit = if (preferences.distanceUnit == DistanceUnit.MILES) {
        tcoSummary.trueCostPerKm * UnitConverter.MILES_TO_KM
    } else tcoSummary.trueCostPerKm

    Scaffold(
        topBar = {
            MotoTopBar(
                title = stringResource(R.string.tco_title),
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(
                        onClick = {
                            haptic.performClick()
                            showAddDialog = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.tco_add_cd))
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
            // TCO Summary Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            stringResource(R.string.tco_breakdown_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.tco_fuel_total), modifier = Modifier.weight(1f))
                            Text(
                                String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, tcoSummary.fuelTotalCost),
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.tco_expenses_total), modifier = Modifier.weight(1f))
                            Text(
                                String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, tcoSummary.totalExpenseCost),
                                fontWeight = FontWeight.Bold
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.tco_grand_total), fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                            Text(
                                String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, tcoSummary.grandTotalCost),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.tco_true_cost, preferences.distanceUnit.symbol), modifier = Modifier.weight(1f))
                            Text(
                                String.format(Locale.US, "%s%.2f", preferences.currencySymbol, trueCostPerDisplayUnit),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            item {
                CostHistoryCard(fuelEntries = fuelEntries, expenses = expenses, preferences = preferences)
            }

            if (allVehicles.size > 1) {
                item {
                    VehicleComparisonCard(figures = allVehicles, preferences = preferences)
                }
            }

            item {
                Text(
                    stringResource(R.string.tco_recorded_header),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (expenses.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.tco_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(newestFirst, key = { it.id }, contentType = { "expense" }) { expense ->
                    TcoExpenseCard(
                        expense = expense,
                        preferences = preferences,
                        onDelete = {
                            haptic.performTick()
                            pendingDeleteExpense = expense
                        }
                    )
                }
            }
        }
    }

    if (pendingDeleteExpense != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.tco_delete_title),
            message = stringResource(R.string.tco_delete_message, pendingDeleteExpense!!.category),
            onConfirm = {
                onDeleteExpense(pendingDeleteExpense!!)
                pendingDeleteExpense = null
            },
            onDismiss = { pendingDeleteExpense = null }
        )
    }

    if (showAddDialog) {
        AddExpenseDialog(
            vehicleId = vehicle.id,
            preferences = preferences,
            onDismiss = { showAddDialog = false },
            onSave = { expense ->
                haptic.performSuccess()
                onAddExpense(expense)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun TcoExpenseCard(
    expense: TcoExpenseEntity,
    preferences: AppPreferences,
    onDelete: () -> Unit
) {
    val dateFormat = remember(preferences.dateFormatPattern) {
        SimpleDateFormat(preferences.dateFormatPattern, Locale.getDefault())
    }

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
                Text(expense.category, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(dateFormat.format(Date(expense.timestamp)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!expense.notes.isNullOrBlank()) {
                    Text(expense.notes, style = MaterialTheme.typography.bodySmall)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format(Locale.US, "%s%,.2f", preferences.currencySymbol, expense.amount),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddExpenseDialog(
    vehicleId: Long,
    preferences: AppPreferences,
    onDismiss: () -> Unit,
    onSave: (TcoExpenseEntity) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(ExpenseCategory.INSURANCE.displayName) }
    var amountText by remember { mutableStateOf("") }
    var notesText by remember { mutableStateOf("") }
    var timestamp by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var categoryExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tco_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = selectedCategory,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.tco_field_category)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        ExpenseCategory.entries.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.displayName) },
                                onClick = {
                                    selectedCategory = cat.displayName
                                    categoryExpanded = false
                                },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }

                DateField(
                    label = stringResource(R.string.tco_field_date),
                    epochDay = EpochDays.of(timestamp),
                    dateFormatPattern = preferences.dateFormatPattern,
                    onPick = { timestamp = EpochDays.withDay(timestamp, it) }
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(stringResource(R.string.tco_field_amount, preferences.currencySymbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text(stringResource(R.string.tco_field_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    // Many keyboards type a comma for the decimal point
                    val amt = amountText.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                    if (amt > 0.0 && amt.isFinite()) {
                        onSave(
                            TcoExpenseEntity(
                                vehicleId = vehicleId,
                                timestamp = timestamp,
                                category = selectedCategory,
                                amount = amt,
                                notes = notesText.takeIf { it.isNotBlank() }
                            )
                        )
                    }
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
