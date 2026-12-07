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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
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

    SectionCard("Per-printer notifications", modifier) {
        Text(
            "Override the global event switches for one printer. Muting always wins.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (profiles.isEmpty()) {
            Text("No printers configured.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                settings.lowSpoolThresholdPercent?.let { "Low-spool threshold: $it%" } ?: "Low-spool threshold: Off",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { editingThreshold = true }) { Text("Set") }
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
                    Text(if (overrides == null) "Customise" else "Edit")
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
        title = { Text("Low-spool threshold") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Notify when an AMS tray is at or below this percentage. Leave blank to turn low-spool alerts off.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Percentage (0–100)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = !valid,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(parsed.takeIf { text.isNotBlank() }) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun overrideSummary(overrides: PrinterNotificationOverrides?): String {
    if (overrides == null) return "Using global settings"
    if (overrides.muted) return "Muted · no notifications"
    val custom = buildList {
        if (overrides.notifyPrintStarted != null) add("started")
        if (overrides.notifyPrintFinished != null) add("finished")
        if (overrides.notifyPrintPaused != null) add("pause/resume")
        if (overrides.notifyErrors != null) add("errors")
        if (overrides.notifyStatusMessages != null) add("status")
        if (overrides.notifyProgress != null || overrides.progressNotifyStep != null) add("progress")
        if (overrides.notifyCameraImage != null) add("camera image")
        if (overrides.notifyLowSpool != null) add("low spool")
    }
    return if (custom.isEmpty()) "Using global settings" else "Custom: ${custom.joinToString()}"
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
                    "Inherit uses the global switch. An explicit on or off applies only to this printer.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Mute this printer", style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = muted, onCheckedChange = { muted = it })
                }
                if (!muted) {
                    EventOverride("Print started", started, global.notifyPrintStarted) { started = it }
                    EventOverride("Print finished", finished, global.notifyPrintFinished) { finished = it }
                    EventOverride("Pause / resume", paused, global.notifyPrintPaused) { paused = it }
                    EventOverride("Errors and failures", errors, global.notifyErrors) { errors = it }
                    EventOverride("Status messages", status, global.notifyStatusMessages) { status = it }
                    EventOverride("Progress", progress, global.notifyProgress) { progress = it }
                    OutlinedTextField(
                        value = stepText,
                        onValueChange = { stepText = it.filter(Char::isDigit).take(2) },
                        label = {
                            Text("Progress step % (blank = global ${global.progressNotifyStep})")
                        },
                        singleLine = true,
                        isError = !stepValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    if (!stepValid) {
                        Text(
                            "Use a step from 5 to 50, or leave blank.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    EventOverride("Camera image", camera, global.notifyCameraImage) { camera = it }
                    EventOverride(
                        "Low spool",
                        lowSpool,
                        global.lowSpoolThresholdPercent != null,
                    ) { lowSpool = it }
                    Text(
                        global.lowSpoolThresholdPercent?.let { "Low-spool threshold: $it% (global)." }
                            ?: "Low-spool notifications are off until a global threshold is set.",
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
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null) }) { Text("Use global") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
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
                "Global ${if (global) "on" else "off"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = value == null,
                onClick = { onChange(null) },
                label = { Text("Inherit") },
            )
            FilterChip(
                selected = value == true,
                onClick = { onChange(true) },
                label = { Text("On") },
            )
            FilterChip(
                selected = value == false,
                onClick = { onChange(false) },
                label = { Text("Off") },
            )
        }
    }
}
