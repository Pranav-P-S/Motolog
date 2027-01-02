package com.example.motolog

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.example.motolog.data.db.FuelEntryEntity
import com.example.motolog.data.db.MotoLogDatabase
import com.example.motolog.data.db.VehicleEntity
import com.example.motolog.data.repository.MotoLogRepository
import com.example.motolog.data.repository.PreferencesRepository
import com.example.motolog.data.vault.DataBackupRestoreManager
import com.example.motolog.data.vault.FullBackupData
import com.example.motolog.data.vault.LocalMediaVault
import com.example.motolog.domain.tco.VehicleComparison
import com.example.motolog.service.MotoLogAppWidgetProvider
import com.example.motolog.ui.components.BiometricPromptGate
import com.example.motolog.ui.components.HapticManager
import com.example.motolog.ui.components.LocalHapticManager
import com.example.motolog.ui.screens.*
import com.example.motolog.ui.theme.MotoLogTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

class MainActivity : AppCompatActivity() {

    private val database by lazy { MotoLogDatabase.getInstance(applicationContext) }
    private val repository by lazy { MotoLogRepository(database) }
    private val preferencesRepository by lazy { PreferencesRepository(applicationContext) }
    private val hapticManager by lazy { HapticManager(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isRapidEntry = intent.getStringExtra(EXTRA_ACTION) == ACTION_RAPID_FUEL_ENTRY

        setContent {
            val preferences by preferencesRepository.preferences.collectAsState()
            SideEffect {
                hapticManager.isHapticsEnabled = preferences.hapticsEnabled
            }

            var isAuthenticated by rememberSaveable { mutableStateOf(!preferences.biometricLockEnabled) }
            var biometricUnavailable by rememberSaveable { mutableStateOf(false) }

            fun requestUnlock() {
                try {
                    if (BiometricPromptGate.canAuthenticate(this@MainActivity)) {
                        BiometricPromptGate.showPrompt(
                            activity = this@MainActivity,
                            onSuccess = { isAuthenticated = true },
                            onError = { /* Wait for authentication */ }
                        )
                    } else {
                        // Lock enabled but no usable biometric/credential
                        // provider: stay locked with an explanation instead
                        // of silently opening the vault.
                        biometricUnavailable = true
                    }
                } catch (t: Throwable) {
                    // Hardware/provider error: stay locked with an
                    // explanation rather than failing open.
                    biometricUnavailable = true
                }
            }

            // App lock: re-secure whenever the app leaves the foreground
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, preferences.biometricLockEnabled) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE && preferences.biometricLockEnabled) {
                        isAuthenticated = false
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(preferences.biometricLockEnabled, isAuthenticated) {
                if (preferences.biometricLockEnabled && !isAuthenticated) {
                    requestUnlock()
                }
            }

            // Android 13+ runtime notification permission for maintenance alerts
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { }
            val context = LocalContext.current
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            CompositionLocalProvider(LocalHapticManager provides hapticManager) {
                MotoLogTheme(
                    themeMode = preferences.themeMode,
                    dynamicColor = preferences.dynamicColor
                ) {
                    Surface(
                        // Android 15+ ignores adjustResize, so make room for the keyboard here.
                        modifier = Modifier.fillMaxSize().imePadding(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (biometricUnavailable && !isAuthenticated) {
                            // Fail-CLOSED: the lock is enabled but no usable
                            // biometric/credential provider exists. Never open
                            // the vault silently in this state.
                            Column(
                                modifier = Modifier.fillMaxSize().padding(32.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "App lock is enabled, but no screen lock " +
                                        "is set up on this device.",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                Text(
                                    "Your data is not protected until you set a " +
                                        "PIN or fingerprint in Android settings, or " +
                                        "disable the app lock in Settings.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 16.dp)
                                )
                                Button(onClick = { finish() }) {
                                    Text("Close app")
                                }
                            }
                        } else if (isAuthenticated) {
                            MainAppNavigation(
                                repository = repository,
                                preferencesRepository = preferencesRepository,
                                isRapidEntry = isRapidEntry
                            )
                        } else {
                            BiometricLockFallbackScreen(
                                onRetry = { requestUnlock() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BiometricLockFallbackScreen(onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            Column(
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
                Text(
                    stringResource(R.string.lock_title),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    stringResource(R.string.lock_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onRetry,
                    modifier = Modifier.size(width = 160.dp, height = 48.dp)
                ) {
                    Text(stringResource(R.string.lock_unlock))
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen() = Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator()
}

@Composable
fun MainAppNavigation(
    repository: MotoLogRepository,
    preferencesRepository: PreferencesRepository,
    isRapidEntry: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mediaVault = remember { LocalMediaVault(context) }
    val preferences by preferencesRepository.preferences.collectAsState()
    val vehicles by remember { repository.getAllVehicles() }.collectAsState(initial = null)

    val navController = rememberNavController()

    // Loading state while checking vehicles
    if (vehicles == null) {
        LoadingScreen()
        return
    }

    val vehicleList = vehicles!!

    // Zero-State Onboarding: Route directly to AddVehicleScreen if database is empty
    if (vehicleList.isEmpty()) {
        AddVehicleScreen(
            canNavigateBack = false,
            onNavigateBack = {},
            onSaveVehicle = { newVehicle ->
                scope.launch {
                    val newId = repository.insertVehicle(newVehicle)
                    persistManualCopy(mediaVault, repository, newId, newVehicle.manualPdfPath)
                    MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                }
            }
        )
        return
    }

    // Contextual Default Launch: Default to the most recently updated vehicle.
    // rememberSaveable keeps the rider's selection across navigation and process death;
    // a stale id (e.g. vehicle deleted) falls back to the most recent vehicle.
    var selectedVehicleId by rememberSaveable { mutableStateOf(0L) }
    val currentVehicle = vehicleList.find { it.id == selectedVehicleId } ?: vehicleList.first()

    // Each query is remembered: a new one on every recomposition would read the whole history again.
    val vehicleId = currentVehicle.id
    val loadedFuelEntries by remember(vehicleId) { repository.getFuelEntries(vehicleId) }.collectAsState(initial = null)
    val maintenanceTasks by remember(vehicleId) { repository.getMaintenanceTasks(vehicleId) }.collectAsState(initial = emptyList())
    val tcoExpenses by remember(vehicleId) { repository.getTcoExpenses(vehicleId) }.collectAsState(initial = emptyList())
    val tyreLogs by remember(vehicleId) { repository.getTyreLogs(vehicleId) }.collectAsState(initial = emptyList())
    val serviceLogs by remember(vehicleId) { repository.getServiceLogs(vehicleId) }.collectAsState(initial = emptyList())
    val documents by remember(vehicleId) { repository.getDocuments(vehicleId) }.collectAsState(initial = emptyList())

    // Without this, the first frames would show an empty history, and a form reopened by Android would
    // not find the fill-up it was editing.
    val fuelEntries = loadedFuelEntries
    if (fuelEntries == null) {
        LoadingScreen()
        return
    }

    // Determine initial route based on preferences / launch override
    val initialRoute = remember {
        when {
            isRapidEntry -> ROUTE_FUEL_ENTRY
            preferences.launchScreenOverride == "MAINTENANCE" -> "maintenance"
            preferences.launchScreenOverride == "FUEL" -> ROUTE_FUEL_ENTRY
            else -> "dashboard"
        }
    }

    var showVehiclePicker by remember { mutableStateOf(false) }

    Scaffold(
        bottomBar = {
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = navBackStackEntry?.destination?.route

            // Show bottom navigation on primary screens
            if (currentDestination in listOf("dashboard", "maintenance", "tco", "tyres")) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp
                ) {
                    NavigationBarItem(
                        icon = { Icon(Icons.Default.LocalGasStation, contentDescription = stringResource(R.string.nav_fuel_cd)) },
                        label = { Text(stringResource(R.string.nav_fuel)) },
                        selected = currentDestination == "dashboard",
                        onClick = {
                            navController.navigate("dashboard") {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                    NavigationBarItem(
                        icon = { Icon(Icons.Default.Build, contentDescription = stringResource(R.string.nav_service_cd)) },
                        label = { Text(stringResource(R.string.nav_service)) },
                        selected = currentDestination == "maintenance",
                        onClick = {
                            navController.navigate("maintenance") {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                    NavigationBarItem(
                        icon = { Icon(Icons.Default.AttachMoney, contentDescription = stringResource(R.string.nav_costs_cd)) },
                        label = { Text(stringResource(R.string.nav_costs)) },
                        selected = currentDestination == "tco",
                        onClick = {
                            navController.navigate("tco") {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                    NavigationBarItem(
                        icon = { Icon(Icons.Default.Speed, contentDescription = stringResource(R.string.nav_tyres_cd)) },
                        label = { Text(stringResource(R.string.nav_tyres)) },
                        selected = currentDestination == "tyres",
                        onClick = {
                            navController.navigate("tyres") {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = initialRoute,
            // Consumed, or the screens' own Scaffolds would leave room for the system bars a second time.
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
            enterTransition = { fadeIn(tween(SCREEN_FADE_MS)) },
            exitTransition = { fadeOut(tween(SCREEN_FADE_MS)) }
        ) {
            composable("dashboard") {
                DashboardScreen(
                    vehicle = currentVehicle,
                    fuelEntries = fuelEntries,
                    preferences = preferences,
                    onAddFuelClick = { navController.navigate(ROUTE_FUEL_ENTRY) },
                    onEntryClick = { entry -> navController.navigate("fuel_entry?entryId=${entry.id}") },
                    onDeleteEntry = { entry ->
                        scope.launch {
                            repository.deleteFuelEntry(entry)
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                        }
                    },
                    onOpenSettings = { navController.navigate("settings") },
                    onSwitchVehicle = { showVehiclePicker = true }
                )
            }

            composable("maintenance") {
                MaintenanceScreen(
                    vehicle = currentVehicle,
                    tasks = maintenanceTasks,
                    serviceLogs = serviceLogs,
                    documents = documents,
                    preferences = preferences,
                    onSaveDocument = { document -> scope.launch { repository.saveDocument(document) } },
                    onDeleteDocument = { document -> scope.launch { repository.deleteDocument(document) } },
                    onRecordServiceDone = { task ->
                        scope.launch {
                            repository.recordServicePerformed(task.id, currentVehicle.currentOdometerKm)
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                        }
                    },
                    onUpdateTask = { task -> scope.launch { repository.updateMaintenanceTask(task) } },
                    onDeleteTask = { task -> scope.launch { repository.deleteMaintenanceTask(task) } },
                    onAddTask = { task -> scope.launch { repository.insertMaintenanceTask(task) } },
                    onUpdateStorageChecklist = { json ->
                        scope.launch {
                            repository.updateVehicle(currentVehicle.copy(storagePrepChecklistJson = json))
                        }
                    },
                    onToggleStorageMode = { isStorage ->
                        scope.launch {
                            repository.updateVehicle(currentVehicle.copy(isStorageMode = isStorage))
                        }
                    }
                )
            }

            composable("tco") {
                val figures by remember {
                    combine(
                        repository.getAllVehicles(), repository.getAllFuelEntries(), repository.getAllTcoExpenses(),
                        VehicleComparison::of
                    ).flowOn(Dispatchers.Default)
                }.collectAsState(initial = emptyList())
                TcoExpenseScreen(
                    vehicle = currentVehicle,
                    expenses = tcoExpenses,
                    fuelEntries = fuelEntries,
                    allVehicles = figures,
                    preferences = preferences,
                    onAddExpense = { exp -> scope.launch { repository.insertTcoExpense(exp) } },
                    onDeleteExpense = { exp -> scope.launch { repository.deleteTcoExpense(exp) } },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable("tyres") {
                TyrePressureScreen(
                    vehicle = currentVehicle,
                    logs = tyreLogs,
                    preferences = preferences,
                    onSaveLog = { log -> scope.launch { repository.insertTyreLog(log) } },
                    onDeleteLog = { log -> scope.launch { repository.deleteTyreLog(log) } },
                    onPressureUnitChange = { unit ->
                        preferencesRepository.updatePreferences { it.copy(pressureUnit = unit) }
                    },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "fuel_entry?entryId={entryId}",
                arguments = listOf(navArgument("entryId") {
                    type = NavType.StringType
                    defaultValue = ""
                })
            ) { backStackEntry ->
                val entryId = backStackEntry.arguments?.getString("entryId")?.toLongOrNull() ?: -1L
                val existingEntry = remember(fuelEntries, entryId) { fuelEntries.firstOrNull { it.id == entryId } }
                val baselineOdo = remember(fuelEntries, entryId) { previousFillOdometer(fuelEntries, entryId) }

                FuelEntryScreen(
                    vehicle = currentVehicle,
                    existingEntry = existingEntry,
                    previousOdometerKm = baselineOdo,
                    preferences = preferences,
                    onNavigateBack = { navController.popBackStack() },
                    onSaveEntry = { entry ->
                        scope.launch {
                            if (existingEntry != null) {
                                repository.updateFuelEntry(entry)
                            } else {
                                repository.insertFuelEntry(entry)
                            }
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                            // When the entry form is the start destination
                            // (rapid-entry tile/launch override) there is
                            // nothing to pop back to: land on the dashboard
                            // instead, otherwise a Save re-tap duplicates the
                            // fill-up.
                            if (navController.previousBackStackEntry == null) {
                                navController.navigate("dashboard") {
                                    popUpTo(navController.graph.startDestinationId) { inclusive = true }
                                }
                            } else {
                                navController.popBackStack()
                            }
                        }
                    }
                )
            }

            composable("settings") {
                SettingsScreen(
                    currentVehicle = currentVehicle,
                    vehicles = vehicleList,
                    fuelEntries = fuelEntries,
                    maintenanceTasks = maintenanceTasks,
                    preferencesRepository = preferencesRepository,
                    onImportEntries = { importedList ->
                        scope.launch {
                            val fresh = DataBackupRestoreManager.deduplicateImported(
                                repository.getFuelEntriesSync(currentVehicle.id),
                                importedList
                            )
                            repository.insertFuelEntries(fresh)
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                        }
                    },
                    onEditVehicle = { vehicleId -> navController.navigate("add_vehicle?vehicleId=$vehicleId") },
                    onDeleteVehicle = { vehicle ->
                        scope.launch {
                            deleteVehicleWithFiles(repository, mediaVault, vehicle)
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                        }
                    },
                    onCreateFullBackup = { outputStream ->
                        repository.exportAllData().let { DataBackupRestoreManager.exportBackupZip(it, outputStream) }
                    },
                    onPreviewRestore = { inputStream ->
                        DataBackupRestoreManager.importBackup(inputStream)
                    },
                    onRestoreBackup = { backup, openFile ->
                        restoreWithFiles(repository, mediaVault, backup, openFile).also {
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                        }
                    },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "add_vehicle?vehicleId={vehicleId}",
                arguments = listOf(navArgument("vehicleId") {
                    type = NavType.StringType
                    defaultValue = ""
                })
            ) { backStackEntry ->
                val editId = backStackEntry.arguments?.getString("vehicleId")?.toLongOrNull() ?: -1L
                val existingVehicle = vehicleList.firstOrNull { it.id == editId }

                AddVehicleScreen(
                    canNavigateBack = true,
                    onNavigateBack = { navController.popBackStack() },
                    existingVehicle = existingVehicle,
                    onSaveVehicle = { vehicle ->
                        scope.launch {
                            if (existingVehicle != null) {
                                repository.updateVehicle(vehicle)
                                // A newly attached PDF (content URI) is copied into the vault;
                                // the stored internal path is kept as-is.
                                if (vehicle.manualPdfPath?.startsWith("content:") == true) {
                                    persistManualCopy(mediaVault, repository, existingVehicle.id, vehicle.manualPdfPath)
                                }
                            } else {
                                val newId = repository.insertVehicle(vehicle)
                                persistManualCopy(mediaVault, repository, newId, vehicle.manualPdfPath)
                                selectedVehicleId = newId
                            }
                            MotoLogAppWidgetProvider.sendUpdateBroadcast(context)
                            navController.popBackStack()
                        }
                    }
                )
            }
        }
    }

    // Vehicle Switcher Dialog
    if (showVehiclePicker) {
        AlertDialog(
            onDismissRequest = { showVehiclePicker = false },
            title = { Text(stringResource(R.string.picker_title)) },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(vehicleList) { v ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedVehicleId = v.id
                                    showVehiclePicker = false
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = if (v.id == currentVehicle.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.picker_vehicle_row,
                                    v.year, v.make, v.model, v.currentOdometerKm.toInt()
                                ),
                                modifier = Modifier.padding(16.dp),
                                fontWeight = if (v.id == currentVehicle.id) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVehiclePicker = false
                        navController.navigate("add_vehicle")
                    },
                    modifier = Modifier.size(width = 160.dp, height = 48.dp)
                ) {
                    Text(stringResource(R.string.picker_add_another))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showVehiclePicker = false },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

/**
 * Copies the picked SAF manual PDF into the internal vault so it survives the loss of
 * the temporary content-URI grant, and points the vehicle row at the persisted file.
 */
private suspend fun persistManualCopy(
    mediaVault: LocalMediaVault,
    repository: MotoLogRepository,
    vehicleId: Long,
    manualPdfPath: String?
) {
    if (manualPdfPath == null || !manualPdfPath.startsWith("content:")) return
    val copiedPath = withContext(Dispatchers.IO) {
        runCatching { mediaVault.saveOfflineManual(Uri.parse(manualPdfPath), vehicleId) }.getOrNull()
    } ?: return
    repository.getVehicle(vehicleId)?.let { vehicle ->
        repository.updateVehicle(vehicle.copy(manualPdfPath = copiedPath))
    }
}

/**
 * Removes the vehicle plus its vault artifacts (receipt photos, workshop manual).
 * Database rows go through the foreign-key cascade.
 */
private suspend fun deleteVehicleWithFiles(
    repository: MotoLogRepository,
    mediaVault: LocalMediaVault,
    vehicle: VehicleEntity
) = withContext(Dispatchers.IO) {
    repository.getFuelEntriesSync(vehicle.id).forEach { entry ->
        mediaVault.deleteFile(entry.receiptImagePath)
    }
    mediaVault.deleteFile(vehicle.manualPdfPath)
    repository.deleteVehicle(vehicle)
}

/**
 * Replaces all records with a backup and puts its photos and manuals in the vault.
 * Nothing changes if any part of it fails. Leaving the screen does not interrupt it: stopping between
 * the records and the clean-up could delete photos that the new records need.
 */
private suspend fun restoreWithFiles(
    repository: MotoLogRepository,
    mediaVault: LocalMediaVault,
    backup: FullBackupData,
    openFile: () -> InputStream?
): Boolean = withContext(NonCancellable + Dispatchers.IO) {
    var files = emptyMap<String, File>()
    runCatching {
        val replaced = repository.exportAllData().filePaths
        files = (openFile() ?: error("Cannot open backup")).use {
            DataBackupRestoreManager.extractBackupFiles(
                it, backup.filePaths.map { path -> File(path).name }.toSet(), mediaVault.freeSpace, mediaVault::newRestoredFile
            )
        }
        // Older backups hold no files, but on the same phone the photos may still be there.
        val restored = backup.mapFilePaths { path ->
            files[File(path).name]?.absolutePath ?: path.takeIf(mediaVault::holds)
        }
        repository.restoreAllData(restored)
        if (files.isNotEmpty()) (replaced - restored.filePaths.toSet()).forEach(mediaVault::deleteFile)
    }.onFailure {
        files.values.forEach { file -> file.delete() }
    }.isSuccess
}

/**
 * Odometer of the fill-up immediately preceding [entryId] (odometer order), used as the
 * trip baseline when editing a historical entry. Falls back to the entry's own recorded
 * baseline for the oldest fill-up. Returns -1.0 when unknown (new entry).
 */
private fun previousFillOdometer(entries: List<FuelEntryEntity>, entryId: Long): Double {
    val sorted = entries.sortedWith(compareBy({ it.odometerKm }, { it.timestamp }))
    val index = sorted.indexOfFirst { it.id == entryId }
    if (index < 0) return -1.0
    if (index > 0) return sorted[index - 1].odometerKm
    val oldest = sorted[0]
    return if (oldest.tripDistanceKm > 0) oldest.odometerKm - oldest.tripDistanceKm else -1.0
}

private const val EXTRA_ACTION = "EXTRA_ACTION"
private const val ACTION_RAPID_FUEL_ENTRY = "RAPID_FUEL_ENTRY"
private const val ROUTE_FUEL_ENTRY = "fuel_entry"
private const val SCREEN_FADE_MS = 220
