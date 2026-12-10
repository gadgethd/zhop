package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrintReadiness
import io.github.hermesgadget.zhop.core.model.PrintReadinessResult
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
    StartPrintDialogBody(file, isBambu, isBambuLan, hasAms, onDismiss,
        reportFor = null, onStart = { options, _, _ -> onStart(options); true })
}

/** Integration overload: review the selected file before sending any start request. */
@Composable
internal fun StartPrintDialog(
    file: PrintFile,
    requestId: Long,
    viewModel: PrinterDetailViewModel,
    isBambu: Boolean,
    isBambuLan: Boolean = false,
    hasAms: Boolean,
    onDismiss: () -> Unit,
) {
    val settings = (LocalContext.current.applicationContext as? ZhopApplication)?.container?.settingsStore
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    var review by remember(requestId, file, viewModel) { mutableStateOf<PrintStartReview?>(null) }
    LaunchedEffect(requestId, file, viewModel, settings) {
        review = viewModel.preparePrintStart(requestId, file, settings)
    }
    StartPrintDialogBody(
        file, isBambu, isBambuLan, hasAms, onDismiss,
        reportFor = { options -> review?.evaluate(snapshot, options) },
        onStart = { options, shown, acknowledged ->
            val prepared = review
            if (prepared != null && shown != null && viewModel.confirmPrintStart(prepared, options, shown, acknowledged)) {
                onDismiss()
                true
            } else false
        },
    )
}

@Composable
private fun StartPrintDialogBody(
    file: PrintFile,
    isBambu: Boolean,
    isBambuLan: Boolean,
    hasAms: Boolean,
    onDismiss: () -> Unit,
    reportFor: ((StartOptions) -> PrintReadinessResult?)?,
    onStart: (StartOptions, PrintReadinessResult?, Boolean) -> Boolean,
) {
    var chosen by remember(file) { mutableStateOf(StartOptions(useAms = hasAms)) }
    val options = if (!hasAms && isBambu) chosen.copy(useAms = false) else chosen
    val report = reportFor?.invoke(options)
    val requiresAcknowledgement = report?.status in setOf(PrintReadiness.WARNING, PrintReadiness.UNKNOWN)
    var acknowledged by remember(file, options, report) { mutableStateOf(false) }
    var changed by remember(file, options, report) { mutableStateOf(false) }
    val showReadiness = reportFor != null
    val canStart = !showReadiness || report?.permitsStart(acknowledged) == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.printer_start_print_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge)
                if (showReadiness) PrintReadinessDetails(report)
                if (changed) Text(stringResource(R.string.printer_start_changed))
                if (isBambu) {
                    Text(
                        if (isBambuLan) stringResource(R.string.printer_start_bambu_lan)
                        else stringResource(R.string.printer_start_bambuddy),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OptionRow(stringResource(R.string.printer_bed_levelling), options.bedLevelling) { chosen = options.copy(bedLevelling = it) }
                    OptionRow(stringResource(R.string.printer_flow_calibration), options.flowCalibration) { chosen = options.copy(flowCalibration = it) }
                    OptionRow(stringResource(R.string.printer_vibration_calibration), options.vibrationCalibration) {
                        chosen = options.copy(vibrationCalibration = it)
                    }
                    if (hasAms) {
                        OptionRow(stringResource(R.string.printer_use_ams), options.useAms) { chosen = options.copy(useAms = it) }
                    }
                } else {
                    Text(stringResource(R.string.printer_start_moonraker), style = MaterialTheme.typography.bodySmall)
                }
                if (requiresAcknowledgement) {
                    OptionRow(stringResource(R.string.printer_start_acknowledge), acknowledged) { acknowledged = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canStart,
                onClick = {
                    if (!onStart(options, report, acknowledged)) {
                        changed = true
                        acknowledged = false
                    }
                },
            ) { Text(if (requiresAcknowledgement) stringResource(R.string.printer_start_anyway) else stringResource(R.string.common_start)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label)
    }
}

@Composable
internal fun FleetPrintDialog(operation: FleetPrintOperation, state: FleetPrintState) {
    when (state) {
        FleetPrintState.Idle -> Unit
        is FleetPrintState.Choosing -> AlertDialog(
            onDismissRequest = { operation.dismiss(state.id) },
            title = { Text(stringResource(R.string.printer_fleet_title)) },
            text = {
                FleetPrintBody(state.fileName, state.sourceName) {
                    if (state.targets.isEmpty()) {
                        Text(stringResource(R.string.printer_fleet_no_targets))
                    } else {
                        Text(stringResource(R.string.printer_fleet_choose_body))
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
                            stringResource(R.string.printer_fleet_send_body),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { operation.start(state.id) }, enabled = state.selected.isNotEmpty()) {
                    Text(if (state.selected.size <= 1) stringResource(R.string.printer_start_print) else pluralStringResource(R.plurals.printer_start_n_prints, state.selected.size, state.selected.size))
                }
            },
            dismissButton = { TextButton(onClick = { operation.dismiss(state.id) }) { Text(stringResource(R.string.common_cancel)) } },
        )
        is FleetPrintState.Submitted -> AlertDialog(
            onDismissRequest = { operation.dismiss(state.id) },
            title = { Text(if (state.running) stringResource(R.string.printer_fleet_sending) else stringResource(R.string.printer_fleet_results)) },
            text = {
                FleetPrintBody(state.fileName, state.sourceName) {
                    state.results.forEach { result ->
                        Text(result.target.name, style = MaterialTheme.typography.titleSmall)
                        Text(result.status.label(), style = MaterialTheme.typography.bodyMedium)
                        (result.detail ?: result.detailRes?.let { stringResource(it) })?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (!state.running && state.results.any { it.status == FleetTargetStatus.UNKNOWN }) {
                        Text(stringResource(R.string.printer_fleet_unconfirmed_hint))
                    }
                }
            },
            confirmButton = {
                if (!state.running) TextButton(onClick = { operation.dismiss(state.id) }) { Text(stringResource(R.string.common_done)) }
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
        Text(stringResource(R.string.printer_fleet_from, sourceName), style = MaterialTheme.typography.bodySmall)
        content()
    }
}

@Composable
private fun FleetTargetStatus.label() = when (this) {
    FleetTargetStatus.WAITING -> stringResource(R.string.printer_waiting)
    FleetTargetStatus.SENDING -> stringResource(R.string.printer_sending)
    FleetTargetStatus.ACKNOWLEDGED -> stringResource(R.string.printer_start_acknowledged)
    FleetTargetStatus.FAILED -> stringResource(R.string.printer_could_not_start)
    FleetTargetStatus.UNKNOWN -> stringResource(R.string.printer_start_not_confirmed)
    FleetTargetStatus.NOT_SENT -> stringResource(R.string.printer_not_sent)
}
