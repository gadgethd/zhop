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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.MaintenanceDueState
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.schedule.scheduleTarget
import io.github.hermesgadget.zhop.service.ScheduledPrinting
import io.github.hermesgadget.zhop.ui.components.SectionCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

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
        change("Could not refresh printer history.") { app.refreshMaintenance(profile) }
    }
    SectionCard("Local maintenance") {
        Text("Counts completed jobs in the printer’s retained history. Service records stay on this phone.")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val refreshed = ledger?.refreshedAt
        if (record != null && refreshed != null) {
            Text("${record.completedPrints} completed prints · ${hours(record.printSeconds)} print hours")
            Text("Last refreshed ${whenText(refreshed)}", style = MaterialTheme.typography.bodySmall)
            if (ledger?.historyReduced == true) {
                Text("Printer history shrank. The reminder is unknown until you record the next service.")
            } else {
                val label = when (record.dueState) {
                    MaintenanceDueState.DUE -> "Service due"
                    MaintenanceDueState.NOT_DUE -> "Service not due"
                    MaintenanceDueState.UNKNOWN -> "No reminder set"
                }
                Text(if (error == null) label else "Last known: $label")
                if (record.serviceHistory.isNotEmpty()) {
                    Text("Since service: ${ledger?.printsSinceService} prints · ${hours(ledger?.secondsSinceService ?: 0)} print hours")
                }
            }
        } else if (!busy) Text("No usage available yet.")
        val intervals = listOfNotNull(record?.intervalPrints?.let { "$it prints" }, record?.intervalPrintSeconds?.let { "${hours(it)} print hours" })
        if (intervals.isNotEmpty()) Text("Remind after ${intervals.joinToString(" or ")}")
        Row {
            TextButton(onClick = { edit = true }, enabled = !busy) { Text("Set reminder") }
            TextButton(onClick = { scope.launch { change("Could not refresh printer history.") { app.refreshMaintenance(profile) } } }, enabled = !busy) { Text("Refresh usage") }
        }
        Row {
            TextButton(onClick = { confirm = true }, enabled = !busy) { Text("Mark done") }
            TextButton(onClick = { history = true }, enabled = !record?.serviceHistory.isNullOrEmpty()) { Text("Service history") }
        }
        if (busy) LinearProgressIndicator()
    }
    if (edit) {
        var prints by remember { mutableStateOf(record?.intervalPrints?.toString().orEmpty()) }
        var printHours by remember { mutableStateOf(record?.intervalPrintSeconds?.div(3600)?.toString().orEmpty()) }
        val count = prints.toLongOrNull()?.takeIf { it > 0 }
        val duration = printHours.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 3600 }?.times(3600)
        AlertDialog(
            onDismissRequest = { edit = false }, title = { Text("Maintenance reminder") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter either limit or both. Leave both blank to clear the reminder.")
                OutlinedTextField(prints, { prints = it }, label = { Text("Completed prints") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(printHours, { printHours = it }, label = { Text("Print hours") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { TextButton(enabled = (prints.isBlank() || count != null) && (printHours.isBlank() || duration != null), onClick = {
                edit = false
                scope.launch { change("Could not save the reminder.") { app.maintenance.setRule(profile.id, target, count, duration) } }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } },
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false }, title = { Text("Record maintenance for ${profile.name}?") },
            text = { Text("Confirm that you completed the service. This logs today’s usage and resets the reminder. It won’t send a command to the printer.") },
            confirmButton = { TextButton(onClick = {
                confirm = false
                scope.launch { change("Could not record service without a fresh usage reading.") { app.refreshMaintenance(profile, markDone = true) } }
            }) { Text("Record service") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
    if (history) {
        AlertDialog(
            onDismissRequest = { history = false }, title = { Text("Service history") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                record?.serviceHistory?.asReversed()?.forEach { event ->
                    Text("${whenText(event.servicedAtEpochMillis)} · ${event.completedPrints} prints · ${hours(event.printSeconds)} print hours")
                }
            } },
            confirmButton = { TextButton(onClick = { history = false }) { Text("Close") } },
        )
    }
}

private fun hours(seconds: Long) = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(seconds / 3600.0)
private fun whenText(at: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
