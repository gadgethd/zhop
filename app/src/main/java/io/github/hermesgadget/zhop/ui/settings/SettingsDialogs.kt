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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.CardSize
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterProfile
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
        title = { Text(stringResource(R.string.settings_new_group)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.settings_group_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = onCreate, enabled = name.isNotBlank()) { Text(stringResource(R.string.settings_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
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
        title = { Text(stringResource(R.string.settings_edit_group)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_group_name)) },
                    singleLine = true,
                )
                if (profiles.isEmpty()) {
                    Text(stringResource(R.string.settings_no_printers_configured), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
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
        title = { Text(stringResource(R.string.settings_edit_printer)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.common_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(stringResource(profile.driver.uiSpec().addressLabel)) },
                    singleLine = true,
                )
                if (profile.driver.uiSpec().serialField) {
                    OutlinedTextField(
                        value = serial,
                        onValueChange = { serial = it },
                        label = { Text(stringResource(R.string.settings_serial_number)) },
                        singleLine = true,
                    )
                }
                Text(stringResource(R.string.settings_card_size), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = cardSize == CardSize.COMPACT,
                        onClick = { cardSize = CardSize.COMPACT },
                        label = { Text(stringResource(R.string.settings_card_size_compact)) },
                    )
                    FilterChip(
                        selected = cardSize != CardSize.COMPACT,
                        onClick = { cardSize = CardSize.STANDARD },
                        label = { Text(stringResource(R.string.settings_card_size_with_camera)) },
                    )
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = {
                        Text(
                            stringResource(R.string.settings_credential_keep_hint, stringResource(profile.driver.uiSpec().credentialLabel)),
                        )
                    },
                    singleLine = true,
                )
                if (hasSecret) {
                    TextButton(onClick = onClearKey) {
                        Text(stringResource(R.string.settings_remove_saved_credential))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, baseUrl, serial, apiKey, cardSize) },
                enabled = name.isNotBlank() && baseUrl.isNotBlank() &&
                    (!profile.driver.uiSpec().serialField || serial.isNotBlank()),
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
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
        title = { Text(stringResource(R.string.settings_export_backup)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_export_backup_body))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeSecrets, onCheckedChange = onIncludeSecretsChange)
                    Text(stringResource(R.string.settings_include_api_keys))
                }
                if (includeSecrets) {
                    Text(
                        stringResource(R.string.settings_include_api_keys_warning),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onExport) { Text(stringResource(R.string.settings_export)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
internal fun BackupMessageDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_backup)) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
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
        title = { Text(stringResource(R.string.settings_remove_printer_title, profile.name)) },
        text = { Text(stringResource(R.string.settings_remove_printer_body)) },
        confirmButton = { TextButton(onClick = onRemove) { Text(stringResource(R.string.common_remove)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
