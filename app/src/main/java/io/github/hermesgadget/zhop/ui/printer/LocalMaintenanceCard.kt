package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.MaintenanceDueState
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.schedule.scheduleTarget
import io.github.hermesgadget.zhop.service.ScheduledPrinting
import io.github.hermesgadget.zhop.ui.components.SectionCard
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Mount in the system sheet only for Moonraker. Driver-reported Bambu items stay on their existing path. */
@Composable
internal fun LocalMaintenanceCard(profile: PrinterProfile) {
    if (profile.driver != DriverType.MOONRAKER) return
    val context = LocalContext.current
    val app = remember(context) { ScheduledPrinting.get(context) }
    val target = remember(profile) { profile.scheduleTarget() }
    val ledger by remember(app, profile.id, target) { app.maintenance.ledger(profile.id, target) }
        .collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var busy by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    var edit by remember(target) { mutableStateOf(false) }
    var confirm by remember(target) { mutableStateOf(false) }
    var history by remember(target) { mutableStateOf(false) }
    val record = ledger?.record
    val refreshFailed = stringResource(R.string.printer_maintenance_refresh_failed)
    val saveFailed = stringResource(R.string.printer_maintenance_save_failed)
    val recordFailed = stringResource(R.string.printer_maintenance_record_failed)

    suspend fun change(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        try { action() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = failure }
        finally { busy = false }
    }

    LaunchedEffect(profile.id, target) {
        change(refreshFailed) { app.refreshMaintenance(profile) }
    }
    SectionCard(stringResource(R.string.printer_local_maintenance)) {
        Text(stringResource(R.string.printer_local_maintenance_body))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val refreshed = ledger?.refreshedAt
        if (record != null && refreshed != null) {
            Text(pluralStringResource(R.plurals.printer_maintenance_totals, record.completedPrints.toInt(), record.completedPrints.toInt(), hours(record.printSeconds)))
            Text(stringResource(R.string.printer_maintenance_last_refreshed, whenText(refreshed)), style = MaterialTheme.typography.bodySmall)
            if (ledger?.historyReduced == true) {
                Text(stringResource(R.string.printer_maintenance_history_shrank))
            } else {
                val label = when (record.dueState) {
                    MaintenanceDueState.DUE -> stringResource(R.string.printer_maintenance_service_due)
                    MaintenanceDueState.NOT_DUE -> stringResource(R.string.printer_maintenance_service_not_due)
                    MaintenanceDueState.UNKNOWN -> stringResource(R.string.printer_maintenance_no_reminder)
                }
                Text(if (error == null) label else stringResource(R.string.printer_maintenance_last_known, label))
                if (record.serviceHistory.isNotEmpty()) {
                    Text(stringResource(R.string.printer_maintenance_since_service, "${ledger?.printsSinceService}", hours(ledger?.secondsSinceService ?: 0)))
                }
            }
        } else if (!busy) Text(stringResource(R.string.printer_maintenance_no_usage))
        val intervals = listOfNotNull(
            record?.intervalPrints?.let { pluralStringResource(R.plurals.printer_maintenance_prints_count, it.toInt(), it.toInt()) },
            record?.intervalPrintSeconds?.let { stringResource(R.string.printer_maintenance_print_hours, hours(it)) },
        )
        if (intervals.isNotEmpty()) Text(stringResource(R.string.printer_maintenance_remind_after, intervals.joinToString(stringResource(R.string.printer_maintenance_or))))
        Row {
            TextButton(onClick = { edit = true }, enabled = !busy) { Text(stringResource(R.string.printer_maintenance_set_reminder)) }
            TextButton(onClick = { scope.launch { change(refreshFailed) { app.refreshMaintenance(profile) } } }, enabled = !busy) { Text(stringResource(R.string.printer_maintenance_refresh_usage)) }
        }
        Row {
            TextButton(onClick = { confirm = true }, enabled = !busy) { Text(stringResource(R.string.printer_maintenance_mark_done)) }
            TextButton(onClick = { history = true }, enabled = !record?.serviceHistory.isNullOrEmpty()) { Text(stringResource(R.string.printer_maintenance_service_history)) }
        }
        if (busy) LinearProgressIndicator()
    }
    if (edit) {
        var prints by remember { mutableStateOf(record?.intervalPrints?.toString().orEmpty()) }
        var printHours by remember { mutableStateOf(record?.intervalPrintSeconds?.div(3600)?.toString().orEmpty()) }
        val count = prints.toLongOrNull()?.takeIf { it > 0 }
        val duration = printHours.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 3600 }?.times(3600)
        AlertDialog(
            onDismissRequest = { edit = false }, title = { Text(stringResource(R.string.printer_maintenance_reminder_title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.printer_maintenance_reminder_body))
                OutlinedTextField(prints, { prints = it }, label = { Text(stringResource(R.string.printer_maintenance_completed_prints)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(printHours, { printHours = it }, label = { Text(stringResource(R.string.printer_maintenance_print_hours_label)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { TextButton(enabled = (prints.isBlank() || count != null) && (printHours.isBlank() || duration != null), onClick = {
                edit = false
                scope.launch { change(saveFailed) { app.maintenance.setRule(profile.id, target, count, duration) } }
            }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.printer_maintenance_record_title, profile.name)) },
            text = { Text(stringResource(R.string.printer_maintenance_record_body)) },
            confirmButton = { TextButton(onClick = {
                confirm = false
                scope.launch { change(recordFailed) { app.refreshMaintenance(profile, markDone = true) } }
            }) { Text(stringResource(R.string.printer_maintenance_record_service)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (history) {
        AlertDialog(
            onDismissRequest = { history = false }, title = { Text(stringResource(R.string.printer_maintenance_service_history)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                record?.serviceHistory?.asReversed()?.forEach { event ->
                    Text(pluralStringResource(R.plurals.printer_maintenance_history_row, event.completedPrints.toInt(), whenText(event.servicedAtEpochMillis), event.completedPrints.toInt(), hours(event.printSeconds)))
                }
            } },
            confirmButton = { TextButton(onClick = { history = false }) { Text(stringResource(R.string.common_close)) } },
        )
    }
}

private fun hours(seconds: Long) = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(seconds / 3600.0)
private fun whenText(at: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
