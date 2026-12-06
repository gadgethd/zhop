package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.model.PrintFile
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
internal fun FleetPrintDialog(operation: FleetPrintOperation, state: FleetPrintState) {
    when (state) {
        FleetPrintState.Idle -> Unit
        is FleetPrintState.Choosing -> AlertDialog(
            onDismissRequest = { operation.dismiss(state.id) },
            title = { Text("Print on several printers") },
            text = {
                FleetPrintBody(state.fileName, state.sourceName) {
                    if (state.targets.isEmpty()) {
                        Text("No other visible printers use the same connection type.")
                    } else {
                        Text("Choose destinations. These printers use the same connection type, but may not be ready or able to receive this file.")
                        state.targets.forEach { target ->
                            val checked = target.id in state.selected
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                    value = checked,
                                    role = Role.Checkbox,
                                    onValueChange = { operation.toggle(state.id, target.id) },
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Text(target.name)
                            }
                        }
                        Text(
                            "Zhop sends a start request to each selected printer. If Zhop closes mid-batch, check the printers before starting again.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { operation.start(state.id) }, enabled = state.selected.isNotEmpty()) {
                    Text(if (state.selected.size <= 1) "Start print" else "Start ${state.selected.size} prints")
                }
            },
            dismissButton = { TextButton(onClick = { operation.dismiss(state.id) }) { Text("Cancel") } },
        )
        is FleetPrintState.Submitted -> AlertDialog(
            onDismissRequest = { operation.dismiss(state.id) },
            title = { Text(if (state.running) "Sending print requests…" else "Fleet print results") },
            text = {
                FleetPrintBody(state.fileName, state.sourceName) {
                    state.results.forEach { result ->
                        Text(result.target.name, style = MaterialTheme.typography.titleSmall)
                        Text(result.status.label(), style = MaterialTheme.typography.bodyMedium)
                        result.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (!state.running && state.results.any { it.status == FleetTargetStatus.UNKNOWN }) {
                        Text("Check the printers with unconfirmed starts before trying again.")
                    }
                }
            },
            confirmButton = {
                if (!state.running) TextButton(onClick = { operation.dismiss(state.id) }) { Text("Done") }
            },
        )
    }
}

@Composable
private fun FleetPrintBody(fileName: String, sourceName: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(fileName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("From $sourceName", style = MaterialTheme.typography.bodySmall)
        content()
    }
}

private fun FleetTargetStatus.label() = when (this) {
    FleetTargetStatus.WAITING -> "Waiting"
    FleetTargetStatus.SENDING -> "Sending"
    FleetTargetStatus.ACKNOWLEDGED -> "Start acknowledged"
    FleetTargetStatus.FAILED -> "Could not start"
    FleetTargetStatus.UNKNOWN -> "Start not confirmed"
    FleetTargetStatus.NOT_SENT -> "Not sent"
}
