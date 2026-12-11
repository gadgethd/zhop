package io.github.hermesgadget.zhop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.ui.components.SectionCard

/**
 * Self-contained per-printer notification editor. The settings screen owns
 * persistence: [onSave] receives null when the printer returns to inheriting
 * every global value.
 */
@Composable
fun PrinterNotificationSettingsSection(
    profiles: List<PrinterProfile>,
    settings: AppSettings,
    onSave: (String, PrinterNotificationOverrides?) -> Unit,
    modifier: Modifier = Modifier,
    onLowSpoolThresholdChanged: (Int?) -> Unit = {},
) {
    var editing by remember { mutableStateOf<PrinterProfile?>(null) }
    var editingThreshold by remember { mutableStateOf(false) }

    SectionCard(stringResource(R.string.settings_per_printer_notifications), modifier) {
        Text(
            stringResource(R.string.settings_per_printer_summary),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (profiles.isEmpty()) {
            Text(stringResource(R.string.settings_no_printers_configured_period), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_low_spool_threshold), style = MaterialTheme.typography.bodyMedium)
                Text(
                    settings.lowSpoolThresholdPercent?.let {
                        stringResource(R.string.settings_low_spool_threshold_percent, it)
                    } ?: stringResource(R.string.settings_low_spool_threshold_off),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { editingThreshold = true }) { Text(stringResource(R.string.common_set)) }
        }
        profiles.forEach { profile ->
            val overrides = settings.printerNotificationOverrides[profile.id]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        overrideSummary(overrides),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { editing = profile }) {
                    Text(stringResource(if (overrides == null) R.string.settings_customise else R.string.common_edit))
                }
            }
        }
    }

    if (editingThreshold) {
        LowSpoolThresholdDialog(
            current = settings.lowSpoolThresholdPercent,
            onSave = { onLowSpoolThresholdChanged(it); editingThreshold = false },
            onDismiss = { editingThreshold = false },
        )
    }

    editing?.let { profile ->
        PrinterNotificationOverrideDialog(
            profile = profile,
            global = settings,
            existing = settings.printerNotificationOverrides[profile.id],
            onSave = { value ->
                onSave(profile.id, value)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun LowSpoolThresholdDialog(current: Int?, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var text by remember(current) { mutableStateOf(current?.toString().orEmpty()) }
    val parsed = text.trim().toIntOrNull()
    val valid = text.isBlank() || parsed in 0..100
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_low_spool_threshold)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_low_spool_threshold_body))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.settings_percentage_range)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = !valid,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(parsed.takeIf { text.isNotBlank() }) }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun overrideSummary(overrides: PrinterNotificationOverrides?): String {
    if (overrides == null) return stringResource(R.string.settings_using_global_settings)
    if (overrides.muted) return stringResource(R.string.settings_muted_no_notifications)
    val custom = mutableListOf<String>()
    if (overrides.notifyPrintStarted != null) custom += stringResource(R.string.settings_override_started)
    if (overrides.notifyPrintFinished != null) custom += stringResource(R.string.settings_override_finished)
    if (overrides.notifyPrintPaused != null) custom += stringResource(R.string.settings_override_pause_resume)
    if (overrides.notifyErrors != null) custom += stringResource(R.string.settings_override_errors)
    if (overrides.notifyStatusMessages != null) custom += stringResource(R.string.settings_override_status)
    if (overrides.notifyProgress != null || overrides.progressNotifyStep != null) {
        custom += stringResource(R.string.settings_override_progress)
    }
    if (overrides.notifyCameraImage != null) custom += stringResource(R.string.settings_override_camera_image)
    if (overrides.notifyLowSpool != null) custom += stringResource(R.string.settings_override_low_spool)
    return if (custom.isEmpty()) {
        stringResource(R.string.settings_using_global_settings)
    } else {
        stringResource(R.string.settings_override_custom, custom.joinToString())
    }
}

@Composable
private fun PrinterNotificationOverrideDialog(
    profile: PrinterProfile,
    global: AppSettings,
    existing: PrinterNotificationOverrides?,
    onSave: (PrinterNotificationOverrides?) -> Unit,
    onDismiss: () -> Unit,
) {
    var muted by remember(profile.id) { mutableStateOf(existing?.muted ?: false) }
    var started by remember(profile.id) { mutableStateOf(existing?.notifyPrintStarted) }
    var finished by remember(profile.id) { mutableStateOf(existing?.notifyPrintFinished) }
    var paused by remember(profile.id) { mutableStateOf(existing?.notifyPrintPaused) }
    var errors by remember(profile.id) { mutableStateOf(existing?.notifyErrors) }
    var status by remember(profile.id) { mutableStateOf(existing?.notifyStatusMessages) }
    var progress by remember(profile.id) { mutableStateOf(existing?.notifyProgress) }
    var camera by remember(profile.id) { mutableStateOf(existing?.notifyCameraImage) }
    var lowSpool by remember(profile.id) { mutableStateOf(existing?.notifyLowSpool) }
    var stepText by remember(profile.id) {
        mutableStateOf(existing?.progressNotifyStep?.toString().orEmpty())
    }
    val parsedStep = stepText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
    val stepValid = stepText.isBlank() || (parsedStep ?: -1) in 5..50

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(profile.name) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.settings_override_inherit_summary),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.settings_mute_printer), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = muted, onCheckedChange = { muted = it })
                }
                if (!muted) {
                    EventOverride(stringResource(R.string.settings_print_started), started, global.notifyPrintStarted) { started = it }
                    EventOverride(stringResource(R.string.settings_print_finished), finished, global.notifyPrintFinished) { finished = it }
                    EventOverride(stringResource(R.string.settings_event_pause_resume), paused, global.notifyPrintPaused) { paused = it }
                    EventOverride(stringResource(R.string.settings_event_errors_failures), errors, global.notifyErrors) { errors = it }
                    EventOverride(stringResource(R.string.settings_status_messages), status, global.notifyStatusMessages) { status = it }
                    EventOverride(stringResource(R.string.settings_event_progress), progress, global.notifyProgress) { progress = it }
                    OutlinedTextField(
                        value = stepText,
                        onValueChange = { stepText = it.filter(Char::isDigit).take(2) },
                        label = {
                            Text(stringResource(R.string.settings_progress_step_hint, global.progressNotifyStep))
                        },
                        singleLine = true,
                        isError = !stepValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    if (!stepValid) {
                        Text(
                            stringResource(R.string.settings_progress_step_error),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    EventOverride(stringResource(R.string.settings_event_camera_image), camera, global.notifyCameraImage) { camera = it }
                    EventOverride(
                        stringResource(R.string.settings_event_low_spool),
                        lowSpool,
                        global.lowSpoolThresholdPercent != null,
                    ) { lowSpool = it }
                    Text(
                        global.lowSpoolThresholdPercent?.let {
                            stringResource(R.string.settings_low_spool_threshold_percent_global, it)
                        }
                            ?: stringResource(R.string.settings_low_spool_off_global),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = stepValid,
                onClick = {
                    val value = PrinterNotificationOverrides(
                        muted = muted,
                        notifyPrintStarted = started,
                        notifyPrintFinished = finished,
                        notifyPrintPaused = paused,
                        notifyErrors = errors,
                        notifyStatusMessages = status,
                        notifyProgress = progress,
                        progressNotifyStep = parsedStep.takeIf { stepText.isNotBlank() },
                        notifyCameraImage = camera,
                        notifyLowSpool = lowSpool,
                    )
                    onSave(if (value.isEmpty()) null else value)
                },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.settings_use_global)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        },
    )
}

private fun PrinterNotificationOverrides.isEmpty(): Boolean =
    !muted &&
        notifyPrintStarted == null &&
        notifyPrintFinished == null &&
        notifyPrintPaused == null &&
        notifyErrors == null &&
        notifyStatusMessages == null &&
        notifyProgress == null &&
        progressNotifyStep == null &&
        notifyCameraImage == null &&
        notifyLowSpool == null

@Composable
private fun EventOverride(
    title: String,
    value: Boolean?,
    global: Boolean,
    onChange: (Boolean?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(if (global) R.string.settings_global_on else R.string.settings_global_off),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = value == null,
                onClick = { onChange(null) },
                label = { Text(stringResource(R.string.settings_inherit)) },
            )
            FilterChip(
                selected = value == true,
                onClick = { onChange(true) },
                label = { Text(stringResource(R.string.common_on)) },
            )
            FilterChip(
                selected = value == false,
                onClick = { onChange(false) },
                label = { Text(stringResource(R.string.common_off)) },
            )
        }
    }
}
