package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrintScheduleState.*
import io.github.hermesgadget.zhop.core.schedule.*
import io.github.hermesgadget.zhop.service.ScheduledPrinting
import io.github.hermesgadget.zhop.ui.components.SectionCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
private fun minute(text: String): Int? = if (text.matches(Regex("[0-9]{2}:[0-9]{2}"))) {
    runCatching { LocalTime.parse(text) }.getOrNull()?.let { it.hour * 60 + it.minute }
} else null
private fun timeText(minute: Int) = LocalTime.of(minute / 60, minute % 60).format(timeFormat)
private fun ScheduledJob.localStart() = Instant.ofEpochMilli(schedule.requestedAtEpochMillis)
    .atZone(ZoneId.of(schedule.requestedZoneId))

@Composable
internal fun ScheduledPrintsCard(profile: PrinterProfile) {
    if (!profile.driver.supportsSchedule()) return
    val context = LocalContext.current
    val app = remember(context) { ScheduledPrinting.get(context) }
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val jobs by remember(app) { app.scheduler.jobs }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var error by remember(profile.id) { mutableStateOf<String?>(null) }
    var saving by remember(profile.id) { mutableStateOf(false) }
    var config by remember(profile.id) { mutableStateOf(false) }
    var chooseFile by remember(profile.id) { mutableStateOf(false) }
    var selection by remember(profile.id) { mutableStateOf<ScheduleFile?>(null) }
    var editing by remember(profile.id) { mutableStateOf<ScheduledJob?>(null) }
    var cancelling by remember(profile.id) { mutableStateOf<ScheduledJob?>(null) }

    fun change(failure: String, action: suspend () -> Unit) {
        if (saving) return
        saving = true
        error = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { saving = false }
        }
    }

    SectionCard("Scheduled prints") {
        Text("Approximate starts from this phone. Keep it connected to the printer’s network.")
        if (settings?.schedulingEnabled == false) Text("Scheduled printing is off.")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { config = true }, enabled = settings != null && !saving) { Text("Schedule settings") }
            TextButton(onClick = { chooseFile = true }, enabled = settings?.schedulingEnabled == true && !saving) {
                Text("Schedule a print")
            }
        }
        jobs.filter { it.schedule.printerId == profile.id && it.target == profile.scheduleTarget() }
            .sortedWith(compareByDescending<ScheduledJob> { it.pending }.thenByDescending { it.schedule.updatedAtEpochMillis })
            .forEach { job ->
                HorizontalDivider()
                Text(job.file.name, style = MaterialTheme.typography.titleSmall)
                val status = when (job.schedule.state) {
                    SCHEDULED -> "Scheduled"
                    WAITING -> "Waiting"
                    STARTED -> "Start accepted by printer queue"
                    FAILED -> "Failed"
                    CANCELLED -> "Cancelled"
                    UNCONFIRMED -> "Start unconfirmed"
                }
                Text("${job.localStart().format(dateTimeFormat)} · $status")
                job.schedule.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (job.pending) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = job; selection = job.file }, enabled = !saving && settings?.schedulingEnabled == true) { Text("Edit") }
                    TextButton(onClick = { cancelling = job }, enabled = !saving) { Text("Cancel schedule") }
                }
            }
    }
    if (config) settings?.let { current ->
        ScheduleSettingsDialog(current.schedulingEnabled, current.offPeakWindow, { config = false }) { enabled, window ->
            config = false
            change("Could not save schedule settings.") {
                app.settings.setOffPeakWindow(window)
                app.scheduler.changeEnabled(enabled) { app.settings.setSchedulingEnabled(enabled) }
            }
        }
    }
    if (chooseFile) ScheduleFileDialog(app, profile, { chooseFile = false }) {
        chooseFile = false
        editing = null
        selection = it
    }
    selection?.let { file ->
        ScheduleTimeDialog(profile.name, file, editing, settings?.offPeakWindow, { selection = null }) { at, window ->
            val replacement = editing
            selection = null
            change("Could not save the schedule. Check the time and try again.") {
                app.scheduler.save(profile.id, profile.scheduleTarget(), file, at.toInstant().toEpochMilli(), at.zone, window, replacement)
            }
        }
    }
    cancelling?.let { job ->
        AlertDialog(
            onDismissRequest = { cancelling = null }, title = { Text("Cancel this schedule?") },
            text = { Text("Cancelling ${job.file.name} here won’t stop an active print or remove a job already sent to the printer.") },
            confirmButton = { TextButton(onClick = {
                cancelling = null
                change("This schedule can no longer be cancelled. Check the printer’s queue.") { check(app.scheduler.cancel(job)) }
            }) { Text("Cancel schedule") } },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text("Keep schedule") } },
        )
    }
}

@Composable
private fun ScheduleSettingsDialog(enabled: Boolean, window: LocalTimeWindow?, dismiss: () -> Unit, save: (Boolean, LocalTimeWindow?) -> Unit) {
    var allow by remember { mutableStateOf(enabled) }
    var start by remember { mutableStateOf(window?.let { timeText(it.startMinuteOfDay) }.orEmpty()) }
    var end by remember { mutableStateOf(window?.let { timeText(it.endMinuteOfDay) }.orEmpty()) }
    val rule = minute(start)?.let { first -> minute(end)?.takeUnless { it == first }?.let { LocalTimeWindow(first, it) } }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Schedule settings") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Switch(allow, { allow = it }); Text("Allow scheduled starts") }
            Text("Turning this off cancels pending schedules on this phone.")
            Text("Optional off-peak hours (24-hour time). Leave both fields blank to turn off the window. Changes affect new or edited schedules.")
            OutlinedTextField(start, { start = it }, label = { Text("Off-peak start (HH:mm)") }, singleLine = true)
            OutlinedTextField(end, { end = it }, label = { Text("Off-peak end (HH:mm)") }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = { save(allow, rule) }, enabled = rule != null || (start.isBlank() && end.isBlank())) { Text("Save") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ScheduleFileDialog(app: ScheduledPrinting, profile: PrinterProfile, dismiss: () -> Unit, select: (ScheduleFile) -> Unit) {
    var files by remember { mutableStateOf<List<ScheduleFile>?>(null) }
    var error by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(profile) {
        try { files = app.files(profile).sortedBy { it.name.lowercase() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Choose a print file") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val loaded = files
            when {
                error -> Text("Could not load files from the printer server.")
                loaded == null -> CircularProgressIndicator()
                loaded.isEmpty() -> Text("No files available to schedule.")
                else -> {
                    OutlinedTextField(query, { query = it }, label = { Text("Find a file") }, singleLine = true)
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(loaded.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) { file ->
                            TextButton(onClick = { select(file) }) { Text(file.name) }
                        }
                    }
                }
            }
        } },
        confirmButton = { TextButton(onClick = dismiss) { Text("Close") } },
    )
}

@Composable
private fun ScheduleTimeDialog(
    printer: String, file: ScheduleFile, editing: ScheduledJob?, window: LocalTimeWindow?, dismiss: () -> Unit,
    save: (ZonedDateTime, LocalTimeWindow?) -> Unit,
) {
    val zone = remember { editing?.localStart()?.zone ?: ZoneId.systemDefault() }
    val initial = remember { editing?.localStart() ?: ZonedDateTime.now(zone).plusMinutes(5) }
    var offPeak by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf(initial.toLocalDate().toString()) }
    var time by remember { mutableStateOf(initial.format(timeFormat)) }
    val local = runCatching { LocalDate.parse(date).atTime(LocalTime.ofSecondOfDay(minute(time)!!.toLong() * 60)) }.getOrNull()
    val at = local?.takeIf { zone.rules.getValidOffsets(it).size == 1 }?.atZone(zone)
    val valid = at?.isAfter(ZonedDateTime.now(zone)) == true && (!offPeak || (window != null && offPeakEnd(at, window) != null))
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(if (editing == null) "Confirm scheduled start" else "Confirm new start time") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${file.name} on $printer")
            Text("This can start the printer while Zhop is closed. Confirm the plate will be clear and the correct material is loaded. The start time is approximate.")
            if (window != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(offPeak, { checked ->
                    offPeak = checked
                    if (checked) {
                        val next = nextOffPeak(ZonedDateTime.now(zone).plusMinutes(2).withSecond(0).withNano(0), window)
                        date = next.toLocalDate().toString()
                        time = next.format(timeFormat)
                    }
                })
                Text("Off-peak (${timeText(window.startMinuteOfDay)}–${timeText(window.endMinuteOfDay)})")
            }
            OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true)
            OutlinedTextField(time, { time = it }, label = { Text("Time (HH:mm)") }, singleLine = true)
            Text(zone.id)
            if (!valid) Text("Choose a future local time${if (offPeak) " within the off-peak window" else ""}.")
        } },
        confirmButton = { TextButton(onClick = { at?.let { save(it, window.takeIf { offPeak }) } }, enabled = valid) { Text("Confirm schedule") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Back") } },
    )
}
