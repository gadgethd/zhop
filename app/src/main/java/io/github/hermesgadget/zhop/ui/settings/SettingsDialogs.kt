package io.github.hermesgadget.zhop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.model.CardSize
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.ui.components.addressLabel
import io.github.hermesgadget.zhop.ui.components.uiSpec
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun NewGroupDialog(
    name: String,
    onNameChange: (String) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New group") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Group name") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = onCreate, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun EditGroupDialog(
    group: PrinterGroup,
    profiles: List<PrinterProfile>,
    onSave: (PrinterGroup) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(group.id) { mutableStateOf(group.name) }
    var ids by remember(group.id) { mutableStateOf(group.printerIds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group name") },
                    singleLine = true,
                )
                if (profiles.isEmpty()) {
                    Text("No printers configured", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    profiles.forEach { profile ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = profile.id in ids,
                                onCheckedChange = { checked ->
                                    ids = if (checked) ids + profile.id else ids - profile.id
                                },
                            )
                            Text(profile.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(group.copy(name = name.trim(), printerIds = ids)) },
                enabled = name.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun EditPrinterDialog(
    profile: PrinterProfile,
    hasSecret: Boolean,
    onSave: (name: String, baseUrl: String, serial: String, apiKey: String?, cardSize: CardSize) -> Unit,
    onClearKey: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var baseUrl by remember(profile.id) { mutableStateOf(profile.baseUrl) }
    var serial by remember(profile.id) {
        mutableStateOf(profile.driverOptions["serial"]?.jsonPrimitive?.contentOrNull.orEmpty())
    }
    var apiKey by remember(profile.id) { mutableStateOf("") }
    var cardSize by remember(profile.id) { mutableStateOf(profile.cardSize) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit printer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(profile.driver.addressLabel()) },
                    singleLine = true,
                )
                if (profile.driver.uiSpec().serialField) {
                    OutlinedTextField(
                        value = serial,
                        onValueChange = { serial = it },
                        label = { Text("Serial number") },
                        singleLine = true,
                    )
                }
                Text("Card size", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = cardSize == CardSize.COMPACT,
                        onClick = { cardSize = CardSize.COMPACT },
                        label = { Text("Compact") },
                    )
                    FilterChip(
                        selected = cardSize != CardSize.COMPACT,
                        onClick = { cardSize = CardSize.STANDARD },
                        label = { Text("With camera") },
                    )
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = {
                        Text(
                            "${profile.driver.uiSpec().credentialLabel} (leave blank to keep)",
                        )
                    },
                    singleLine = true,
                )
                if (hasSecret) {
                    TextButton(onClick = onClearKey) {
                        Text("Remove saved credential")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, baseUrl, serial, apiKey, cardSize) },
                enabled = name.isNotBlank() && baseUrl.isNotBlank() &&
                    (!profile.driver.uiSpec().serialField || serial.isNotBlank()),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun ExportBackupDialog(
    includeSecrets: Boolean,
    onIncludeSecretsChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The file contains printer addresses and groups.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeSecrets, onCheckedChange = onIncludeSecretsChange)
                    Text("Include API keys")
                }
                if (includeSecrets) {
                    Text(
                        "The backup will contain your printer API keys. Keep the file private.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onExport) { Text("Export") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun BackupMessageDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Backup") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
internal fun RemovePrinterDialog(
    profile: PrinterProfile,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${profile.name}?") },
        text = { Text("This removes the printer from Zhop. It does not change the printer itself.") },
        confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
