package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.StartOptions

@Composable
fun StartPrintDialog(
    file: PrintFile,
    isBambu: Boolean,
    isBambuLan: Boolean = false,
    hasAms: Boolean,
    onDismiss: () -> Unit,
    onStart: (StartOptions) -> Unit,
) {
    var options by remember { mutableStateOf(StartOptions(useAms = hasAms)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start print?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge)
                if (isBambu) {
                    Text(
                        if (isBambuLan) "Zhop will start this file directly on the printer."
                        else "Bambuddy will queue and start this file.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OptionRow("Bed levelling", options.bedLevelling) { options = options.copy(bedLevelling = it) }
                    OptionRow("Flow calibration", options.flowCalibration) { options = options.copy(flowCalibration = it) }
                    OptionRow("Vibration calibration", options.vibrationCalibration) {
                        options = options.copy(vibrationCalibration = it)
                    }
                    if (hasAms) {
                        OptionRow("Use AMS", options.useAms) { options = options.copy(useAms = it) }
                    }
                } else {
                    Text("Moonraker will start this file on the printer.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(options) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}

@Composable
fun FleetPrintDialog(
    fileName: String,
    sourceName: String,
    targets: List<PrinterProfile>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onStart: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(targets) { selected = targets.map { it.id }.toSet() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Print on several printers") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fileName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "From $sourceName",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (targets.isEmpty()) {
                    Text("No other compatible printers are configured.")
                } else {
                    targets.forEach { target ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = target.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + target.id else selected - target.id
                                },
                                enabled = !busy,
                            )
                            Text(target.name)
                        }
                    }
                    Text(
                        "This starts a print on every selected printer. Moonraker targets receive a copy of the file first.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onStart(selected) },
                enabled = selected.isNotEmpty() && !busy,
            ) {
                Text(if (busy) "Starting…" else "Start ${selected.size} print${if (selected.size == 1) "" else "s"}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}
