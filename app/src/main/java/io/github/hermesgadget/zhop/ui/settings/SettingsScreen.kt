package io.github.hermesgadget.zhop.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.data.ThemeMode
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.displayName
import io.github.hermesgadget.zhop.ui.rememberAppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = rememberAppViewModel {
        SettingsViewModel(it.repository, it.settingsStore, it.widgetPublisher)
    },
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<PrinterProfile?>(null) }
    var pendingGroupDelete by remember { mutableStateOf<PrinterGroup?>(null) }
    var editingPrinter by remember { mutableStateOf<PrinterProfile?>(null) }
    var showNewGroup by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var editingGroup by remember { mutableStateOf<io.github.hermesgadget.zhop.core.model.PrinterGroup?>(null) }
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.setMonitoringEnabled(true)
        } else {
            viewModel.reportMessage("Notification permission is required for background monitoring.")
        }
    }
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showExportBackup by remember { mutableStateOf(false) }
    var includeSecrets by remember { mutableStateOf(false) }
    var pendingBackupJson by remember { mutableStateOf<String?>(null) }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingBackupJson
        pendingBackupJson = null
        if (uri != null && json != null) {
            val written = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
            }.isSuccess
            if (!written) viewModel.reportMessage("Could not write the backup file.")
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (text != null) viewModel.importBackup(text)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Settings") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard("Appearance") {
                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 31) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("Dynamic colour", style = MaterialTheme.typography.bodyLarge)
                                Text("Use the Android wallpaper palette", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.Switch(checked = settings.dynamicColor, onCheckedChange = viewModel::setDynamicColor)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("AMOLED black", style = MaterialTheme.typography.bodyLarge)
                            Text("Pure black surfaces in dark mode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(checked = settings.amoled, onCheckedChange = viewModel::setAmoled)
                    }
                }
            }

            item {
                SectionCard("Monitoring") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Background monitoring", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Local-only alerts for the events you choose below. No cloud relay.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.monitoringEnabled,
                            onCheckedChange = { enabled ->
                                if (!enabled) {
                                    viewModel.setMonitoringEnabled(false)
                                } else {
                                    val needsPermission = Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    if (needsPermission) {
                                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.setMonitoringEnabled(true)
                                    }
                                }
                            },
                        )
                    }
                    Text("Notify me about", style = MaterialTheme.typography.labelLarge)
                    NotificationToggle(
                        title = "Print started",
                        subtitle = "A new job begins printing.",
                        checked = settings.notifyPrintStarted,
                        onCheckedChange = viewModel::setNotifyPrintStarted,
                    )
                    NotificationToggle(
                        title = "Print finished",
                        subtitle = "The job completes successfully.",
                        checked = settings.notifyPrintFinished,
                        onCheckedChange = viewModel::setNotifyPrintFinished,
                    )
                    NotificationToggle(
                        title = "Pause and resume",
                        subtitle = "The printer pauses or continues a job.",
                        checked = settings.notifyPrintPaused,
                        onCheckedChange = viewModel::setNotifyPrintPaused,
                    )
                    NotificationToggle(
                        title = "Errors and warnings",
                        subtitle = "Failures and messages reported by the printer.",
                        checked = settings.notifyErrors,
                        onCheckedChange = viewModel::setNotifyErrors,
                    )
                    NotificationToggle(
                        title = "Status messages",
                        subtitle = "M117 and short status text from the printer.",
                        checked = settings.notifyStatusMessages,
                        onCheckedChange = viewModel::setNotifyStatusMessages,
                    )
                    NotificationToggle(
                        title = "Progress updates",
                        subtitle = "Periodic snapshots while a job is printing.",
                        checked = settings.notifyProgress,
                        onCheckedChange = viewModel::setNotifyProgress,
                    )
                    if (settings.notifyProgress) {
                        Text(
                            "Progress interval",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 25, 50).forEach { step ->
                                FilterChip(
                                    selected = settings.progressNotifyStep == step,
                                    onClick = { viewModel.setProgressNotifyStep(step) },
                                    label = { Text("$step%") },
                                )
                            }
                        }
                    }
                    NotificationToggle(
                        title = "Camera snapshots",
                        subtitle = "Attach the latest camera image when the printer provides one.",
                        checked = settings.notifyCameraImage,
                        onCheckedChange = viewModel::setNotifyCameraImage,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Temperature overlay", style = MaterialTheme.typography.bodyLarge)
                            Text("Show nozzle and bed temperatures on the live camera.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.cameraTemperatureOverlayEnabled,
                            onCheckedChange = viewModel::setCameraTemperatureOverlayEnabled,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Keep screen awake", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Keep the printer detail screen on while a print is running.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.keepScreenAwake,
                            onCheckedChange = viewModel::setKeepScreenAwake,
                        )
                    }
                }
            }

            item {
                SectionCard("Printers") {
                    if (profiles.isEmpty()) {
                        Text("No printers configured", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        profiles.forEachIndexed { index, profile ->
                            var menuOpen by remember(profile.id) { mutableStateOf(false) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        profile.driver.displayName(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { editingPrinter = profile }) { Text("Edit") }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "More options for ${profile.name}")
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Move up") },
                                            enabled = index > 0,
                                            onClick = {
                                                menuOpen = false
                                                viewModel.movePrinter(profile.id, -1)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Move down") },
                                            enabled = index < profiles.lastIndex,
                                            onClick = {
                                                menuOpen = false
                                                viewModel.movePrinter(profile.id, 1)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Remove", color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuOpen = false
                                                pendingDelete = profile
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SectionCard("Printer groups") {
                    if (settings.groups.isEmpty()) {
                        Text(
                            "No groups yet. Group printers to filter the fleet view.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        settings.groups.forEach { group ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(group.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "${group.printerIds.size} printers",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { editingGroup = group }) { Text("Edit") }
                                IconButton(onClick = { pendingGroupDelete = group }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete ${group.name}")
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        newGroupName = ""
                        showNewGroup = true
                    }) { Text("New group") }
                }
            }

            item {
                SectionCard("Backup") {
                    Text(
                        "Export printers, groups and appearance settings as a JSON file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { showExportBackup = true }) { Text("Export backup") }
                    TextButton(onClick = { importBackupLauncher.launch("application/json") }) { Text("Import backup") }
                    AutomaticBackupControls(settings.automaticBackup)
                }
            }

            item {
                PrinterNotificationSettingsSection(
                    profiles = profiles,
                    settings = settings,
                    onSave = viewModel::setPrinterNotificationOverrides,
                    onLowSpoolThresholdChanged = viewModel::setLowSpoolThresholdPercent,
                )
            }

            item {
                SectionCard("About") {
                    Text("Zhop ${io.github.hermesgadget.zhop.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Text("A LAN-only fleet dashboard for Klipper and Bambu Lab printers.", style = MaterialTheme.typography.bodySmall)
                    Text("GPL-3.0-or-later · no telemetry · no cloud", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showNewGroup) {
        NewGroupDialog(
            name = newGroupName,
            onNameChange = { newGroupName = it },
            onCreate = {
                viewModel.addGroup(newGroupName)
                showNewGroup = false
            },
            onDismiss = { showNewGroup = false },
        )
    }

    editingGroup?.let { group ->
        EditGroupDialog(
            group = group,
            profiles = profiles,
            onSave = {
                viewModel.updateGroup(it)
                editingGroup = null
            },
            onDismiss = { editingGroup = null },
        )
    }

    editingPrinter?.let { profile ->
        EditPrinterDialog(
            profile = profile,
            hasSecret = viewModel.hasSecret(profile.id),
            onSave = { name, baseUrl, serial, apiKey, cardSize ->
                viewModel.updatePrinter(profile, name, baseUrl, serial, apiKey, cardSize)
                editingPrinter = null
            },
            onClearKey = {
                viewModel.clearSecret(profile.id)
                editingPrinter = null
            },
            onDismiss = { editingPrinter = null },
        )
    }

    if (showExportBackup) {
        ExportBackupDialog(
            includeSecrets = includeSecrets,
            onIncludeSecretsChange = { includeSecrets = it },
            onExport = {
                showExportBackup = false
                pendingBackupJson = viewModel.exportBackup(includeSecrets)
                exportBackupLauncher.launch("zhop-backup.json")
            },
            onDismiss = { showExportBackup = false },
        )
    }

    backupMessage?.let { message ->
        BackupMessageDialog(message, viewModel::clearBackupMessage)
    }

    pendingDelete?.let { profile ->
        RemovePrinterDialog(
            profile = profile,
            onRemove = {
                viewModel.removePrinter(profile.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    pendingGroupDelete?.let { group ->
        AlertDialog(
            onDismissRequest = { pendingGroupDelete = null },
            title = { Text("Delete ${group.name}?") },
            text = { Text("This removes the group from Zhop. The printers stay in the fleet.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteGroup(group.id)
                    pendingGroupDelete = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingGroupDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NotificationToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
