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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.data.ThemeMode
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.ui.PaneMode
import io.github.hermesgadget.zhop.core.ui.WindowLayout
import io.github.hermesgadget.zhop.core.ui.rememberWindowLayout
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.uiSpec
import io.github.hermesgadget.zhop.ui.rememberAppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = rememberAppViewModel {
        SettingsViewModel(it.repository, it.settingsStore, it.widgetPublisher, it.profileStore)
    },
    windowLayout: WindowLayout = rememberWindowLayout(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    var selectedSection by rememberSaveable { mutableStateOf(SettingsSection.APPEARANCE) }
    val visibleSection = if (windowLayout.paneMode == PaneMode.SINGLE) null else selectedSection
    var pendingDelete by remember { mutableStateOf<PrinterProfile?>(null) }
    var pendingGroupDelete by remember { mutableStateOf<PrinterGroup?>(null) }
    var editingPrinter by remember { mutableStateOf<PrinterProfile?>(null) }
    var showNewGroup by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var editingGroup by remember { mutableStateOf<io.github.hermesgadget.zhop.core.model.PrinterGroup?>(null) }
    val context = LocalContext.current
    val notificationPermissionRequired = stringResource(R.string.settings_notification_permission_required)
    val backupWriteFailed = stringResource(R.string.settings_backup_write_failed)
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.setMonitoringEnabled(true)
        } else {
            viewModel.reportMessage(notificationPermissionRequired)
        }
    }
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val restorePending by viewModel.restorePending.collectAsStateWithLifecycle()
    val restoring by viewModel.restoring.collectAsStateWithLifecycle()
    val readFailed = stringResource(R.string.backup_read_failed)
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showExportBackup by remember { mutableStateOf(false) }
    var includeSecrets by remember { mutableStateOf(false) }
    val exporting by viewModel.exporting.collectAsStateWithLifecycle()
    val backupWritten = stringResource(R.string.settings_backup_written)
    val resolver = context.applicationContext.contentResolver
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) viewModel.cancelExport()
        else viewModel.writeExport(
            { resolver.openOutputStream(uri, "wt") }, { resolver.openInputStream(uri) }, backupWritten, backupWriteFailed,
        )
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (text != null) viewModel.reviewBackup(text) else viewModel.reportMessage(readFailed)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                title = { Text(stringResource(R.string.common_settings)) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (windowLayout.paneMode == PaneMode.STACKED) {
                SettingsSectionRail(
                    selected = selectedSection,
                    onSelect = { selectedSection = it },
                    horizontal = true,
                )
                if (windowLayout.horizontalHingeHeightDp > 0) {
                    Spacer(Modifier.height(windowLayout.horizontalHingeHeightDp.dp))
                }
            }
            Row(Modifier.fillMaxSize()) {
                if (windowLayout.paneMode == PaneMode.SIDE_BY_SIDE) {
                    SettingsSectionRail(
                        selected = selectedSection,
                        onSelect = { selectedSection = it },
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
            if (visibleSection == null || visibleSection == SettingsSection.APPEARANCE) {
            item {
                SectionCard(stringResource(R.string.settings_appearance)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> R.string.settings_theme_system
                                                ThemeMode.LIGHT -> R.string.settings_theme_light
                                                ThemeMode.DARK -> R.string.settings_theme_dark
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 31) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(stringResource(R.string.settings_dynamic_colour), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.settings_dynamic_colour_summary), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.Switch(checked = settings.dynamicColor, onCheckedChange = viewModel::setDynamicColor)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(stringResource(R.string.settings_amoled), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.settings_amoled_summary), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(checked = settings.amoled, onCheckedChange = viewModel::setAmoled)
                    }
                }
            }
            }

            if (visibleSection == null || visibleSection == SettingsSection.MONITORING) {
            item {
                SectionCard(stringResource(R.string.settings_monitoring)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_background_monitoring), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.settings_background_monitoring_summary),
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
                    Text(stringResource(R.string.settings_notify_me_about), style = MaterialTheme.typography.labelLarge)
                    NotificationToggle(
                        title = stringResource(R.string.settings_print_started),
                        subtitle = stringResource(R.string.settings_print_started_summary),
                        checked = settings.notifyPrintStarted,
                        onCheckedChange = viewModel::setNotifyPrintStarted,
                    )
                    NotificationToggle(
                        title = stringResource(R.string.settings_print_finished),
                        subtitle = stringResource(R.string.settings_print_finished_summary),
                        checked = settings.notifyPrintFinished,
                        onCheckedChange = viewModel::setNotifyPrintFinished,
                    )
                    NotificationToggle(
                        title = stringResource(R.string.settings_pause_and_resume),
                        subtitle = stringResource(R.string.settings_pause_and_resume_summary),
                        checked = settings.notifyPrintPaused,
                        onCheckedChange = viewModel::setNotifyPrintPaused,
                    )
                    NotificationToggle(
                        title = stringResource(R.string.settings_errors_and_warnings),
                        subtitle = stringResource(R.string.settings_errors_and_warnings_summary),
                        checked = settings.notifyErrors,
                        onCheckedChange = viewModel::setNotifyErrors,
                    )
                    NotificationToggle(
                        title = stringResource(R.string.settings_status_messages),
                        subtitle = stringResource(R.string.settings_status_messages_summary),
                        checked = settings.notifyStatusMessages,
                        onCheckedChange = viewModel::setNotifyStatusMessages,
                    )
                    NotificationToggle(
                        title = stringResource(R.string.settings_progress_updates),
                        subtitle = stringResource(R.string.settings_progress_updates_summary),
                        checked = settings.notifyProgress,
                        onCheckedChange = viewModel::setNotifyProgress,
                    )
                    if (settings.notifyProgress) {
                        Text(
                            stringResource(R.string.settings_progress_interval),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 25, 50).forEach { step ->
                                FilterChip(
                                    selected = settings.progressNotifyStep == step,
                                    onClick = { viewModel.setProgressNotifyStep(step) },
                                    label = { Text(stringResource(R.string.settings_percent, step)) },
                                )
                            }
                        }
                    }
                    NotificationToggle(
                        title = stringResource(R.string.settings_camera_snapshots),
                        subtitle = stringResource(R.string.settings_camera_snapshots_summary),
                        checked = settings.notifyCameraImage,
                        onCheckedChange = viewModel::setNotifyCameraImage,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_temperature_overlay), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.settings_temperature_overlay_summary), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.cameraTemperatureOverlayEnabled,
                            onCheckedChange = viewModel::setCameraTemperatureOverlayEnabled,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_keep_screen_awake), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.settings_keep_screen_awake_summary),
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
            }

            if (visibleSection == null || visibleSection == SettingsSection.PRINTERS) {
            item {
                SectionCard(stringResource(R.string.settings_printers)) {
                    if (profiles.isEmpty()) {
                        Text(stringResource(R.string.settings_no_printers_configured), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        profiles.forEachIndexed { index, profile ->
                            var menuOpen by remember(profile.id) { mutableStateOf(false) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        stringResource(profile.driver.uiSpec().displayName),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { editingPrinter = profile }) { Text(stringResource(R.string.common_edit)) }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.settings_more_options_for_printer, profile.name))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.settings_move_up)) },
                                            enabled = index > 0,
                                            onClick = {
                                                menuOpen = false
                                                viewModel.movePrinter(profile.id, -1)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.settings_move_down)) },
                                            enabled = index < profiles.lastIndex,
                                            onClick = {
                                                menuOpen = false
                                                viewModel.movePrinter(profile.id, 1)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_remove), color = MaterialTheme.colorScheme.error) },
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
            }

            if (visibleSection == null || visibleSection == SettingsSection.GROUPS) {
            item {
                SectionCard(stringResource(R.string.settings_printer_groups)) {
                    if (settings.groups.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_no_groups),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        settings.groups.forEach { group ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(group.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        pluralStringResource(R.plurals.settings_printer_count, group.printerIds.size, group.printerIds.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { editingGroup = group }) { Text(stringResource(R.string.common_edit)) }
                                IconButton(onClick = { pendingGroupDelete = group }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.settings_delete_group, group.name))
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        newGroupName = ""
                        showNewGroup = true
                    }) { Text(stringResource(R.string.settings_new_group)) }
                }
            }
            }

            if (visibleSection == null || visibleSection == SettingsSection.BACKUP) {
            item {
                SectionCard(stringResource(R.string.settings_backup)) {
                    Text(
                        stringResource(R.string.settings_backup_export_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (exporting) androidx.compose.material3.LinearProgressIndicator()
                    TextButton(enabled = !exporting && !restoring, onClick = { showExportBackup = true }) { Text(stringResource(R.string.settings_export_backup)) }
                    TextButton(enabled = !restoring && !exporting, onClick = {
                        if (restorePending) viewModel.importBackup(false) else importBackupLauncher.launch("application/json")
                    }) { Text(stringResource(if (restorePending) R.string.restore_resume else R.string.settings_import_backup)) }
                    AutomaticBackupControls(settings.automaticBackup)
                }
            }
            }

            if (visibleSection == null || visibleSection == SettingsSection.NOTIFICATIONS) {
            item {
                PrinterNotificationSettingsSection(
                    profiles = profiles,
                    settings = settings,
                    onSave = viewModel::setPrinterNotificationOverrides,
                    onLowSpoolThresholdChanged = viewModel::setLowSpoolThresholdPercent,
                )
            }
            }

            if (visibleSection == null || visibleSection == SettingsSection.ABOUT) {
            item {
                SectionCard(stringResource(R.string.settings_about)) {
                    Text(stringResource(R.string.settings_about_version, io.github.hermesgadget.zhop.BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_about_description), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.settings_about_license), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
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

    preview?.let { source ->
        var replace by remember(source) { mutableStateOf(false) }
        val conflicts = source.groups.filter { incoming -> settings.groups.any { it.id == incoming.id } }
        AlertDialog(
            onDismissRequest = { viewModel.preview.value = null },
            title = { Text(stringResource(R.string.settings_import_backup)) },
            text = { Column {
                Text(stringResource(R.string.restore_merge))
                if (conflicts.isNotEmpty()) Text(stringResource(R.string.restore_conflicts, conflicts.joinToString { it.name }))
                Row {
                    Checkbox(replace, { replace = it })
                    Text(stringResource(R.string.restore_replace))
                }
            } },
            confirmButton = { TextButton(onClick = { viewModel.importBackup(replace) }) {
                Text(stringResource(if (replace) R.string.restore_confirm_replace else R.string.settings_import_backup))
            } },
            dismissButton = { TextButton(onClick = { viewModel.preview.value = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (showExportBackup) {
        ExportBackupDialog(
            includeSecrets = includeSecrets,
            onIncludeSecretsChange = { includeSecrets = it },
            onExport = {
                showExportBackup = false
                viewModel.prepareExport(includeSecrets)
                try { exportBackupLauncher.launch("zhop-backup.json") }
                catch (_: android.content.ActivityNotFoundException) {
                    viewModel.cancelExport()
                    viewModel.reportMessage(backupWriteFailed)
                }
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
            title = { Text(stringResource(R.string.settings_delete_group_title, group.name)) },
            text = { Text(stringResource(R.string.settings_delete_group_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteGroup(group.id)
                    pendingGroupDelete = null
                }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingGroupDelete = null }) { Text(stringResource(R.string.common_cancel)) } },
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

@Composable
private fun SettingsSectionRail(
    selected: SettingsSection,
    onSelect: (SettingsSection) -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
) {
    if (horizontal) {
        LazyRow(
            modifier = modifier.fillMaxWidth().testTag("settings-section-strip").padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SettingsSection.entries, key = { it.name }) { section ->
                FilterChip(
                    selected = section == selected,
                    onClick = { onSelect(section) },
                    label = { Text(stringResource(section.titleRes)) },
                    leadingIcon = { Icon(section.icon, contentDescription = null) },
                )
            }
        }
    } else {
        LazyColumn(modifier = modifier.width(240.dp).fillMaxHeight().testTag("settings-section-rail").padding(vertical = 8.dp)) {
            items(SettingsSection.entries, key = { it.name }) { section ->
                NavigationDrawerItem(
                    label = { Text(stringResource(section.titleRes)) },
                    icon = { Icon(section.icon, contentDescription = null) },
                    selected = section == selected,
                    onClick = { onSelect(section) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}
