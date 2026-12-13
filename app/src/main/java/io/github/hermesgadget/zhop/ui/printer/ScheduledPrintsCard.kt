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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.PrintScheduleState.*
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.schedule.*
import io.github.hermesgadget.zhop.service.ScheduledPrinting
import io.github.hermesgadget.zhop.ui.components.SectionCard
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    var changing by remember(profile.id) { mutableStateOf(false) }
    val requests by app.cancellations.states.collectAsStateWithLifecycle()
    val request = requests[profile.id]
    val saving = changing || request?.status == CancelStatus.SAVING || request?.status == CancelStatus.COMMITTED
    LaunchedEffect(request, jobs) {
        if (request != null && request.status == CancelStatus.COMMITTED &&
            jobs.any { it.token == request.token && it.schedule.state == CANCELLED }) {
            app.cancellations.acknowledge(profile.id, request)
        }
    }
    var config by remember(profile.id) { mutableStateOf(false) }
    var chooseFile by remember(profile.id) { mutableStateOf(false) }
    var selection by remember(profile.id) { mutableStateOf<ScheduleFile?>(null) }
    var editing by remember(profile.id) { mutableStateOf<ScheduledJob?>(null) }
    var cancelling by remember(profile.id) { mutableStateOf<ScheduledJob?>(null) }
    val scheduleSettingsSaveFailed = stringResource(R.string.printer_schedule_settings_save_failed)
    val scheduleSaveFailed = stringResource(R.string.printer_schedule_save_failed)
    val cancelScheduleFailed = stringResource(R.string.printer_cancel_schedule_failed)

    fun change(failure: String, action: suspend () -> Unit) {
        if (saving) return
        changing = true
        error = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { changing = false }
        }
    }

    SectionCard(stringResource(R.string.printer_scheduled_prints)) {
        Text(stringResource(R.string.printer_schedule_body))
        if (settings?.schedulingEnabled != true) Text(stringResource(R.string.printer_schedule_needs_enable))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (request?.status) {
            CancelStatus.SAVING, CancelStatus.COMMITTED -> Text(stringResource(R.string.schedule_cancelling))
            CancelStatus.WRITE_FAILED, CancelStatus.NO_LONGER_PENDING -> {
                Text(if (request.status == CancelStatus.WRITE_FAILED) stringResource(R.string.schedule_cancel_write_failed)
                    else cancelScheduleFailed, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { app.cancellations.acknowledge(profile.id, request) }) {
                    Text(stringResource(R.string.common_close))
                }
            }
            null -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { config = true }, enabled = settings != null && !saving) { Text(stringResource(R.string.printer_schedule_settings)) }
            TextButton(onClick = { chooseFile = true }, enabled = settings?.schedulingEnabled == true && !saving) {
                Text(stringResource(R.string.printer_schedule_a_print))
            }
        }
        jobs.filter { it.schedule.printerId == profile.id && it.target == profile.scheduleTarget() }
            .sortedWith(compareByDescending<ScheduledJob> { it.pending }.thenByDescending { it.schedule.updatedAtEpochMillis })
            .forEach { job ->
                HorizontalDivider()
                Text(job.file.name, style = MaterialTheme.typography.titleSmall)
                val status = when (job.schedule.state) {
                    SCHEDULED -> stringResource(R.string.printer_schedule_status_scheduled)
                    WAITING -> stringResource(R.string.printer_waiting)
                    STARTED -> stringResource(R.string.printer_schedule_status_started)
                    FAILED -> stringResource(R.string.printer_schedule_status_failed)
                    CANCELLED -> stringResource(R.string.printer_schedule_status_cancelled)
                    UNCONFIRMED -> stringResource(R.string.printer_schedule_status_unconfirmed)
                }
                Text(stringResource(R.string.printer_schedule_line, job.localStart().format(dateTimeFormat), status))
                job.schedule.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (job.pending) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = job; selection = job.file }, enabled = !saving && settings?.schedulingEnabled == true) { Text(stringResource(R.string.common_edit)) }
                    TextButton(onClick = { cancelling = job }, enabled = !saving) { Text(stringResource(R.string.printer_cancel_schedule)) }
                }
            }
    }
    if (config) settings?.let { current ->
        ScheduleSettingsDialog(current.schedulingEnabled, current.offPeakWindow, { config = false }) { enabled, window ->
            config = false
            change(scheduleSettingsSaveFailed) {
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
        ScheduleTimeDialog(profile.name, file, editing, settings?.offPeakWindow, { selection = null }) { at, window, extend ->
            val replacement = editing
            selection = null
            change(scheduleSaveFailed) {
                app.scheduler.save(profile.id, profile.scheduleTarget(), file, at.toInstant().toEpochMilli(), at.zone, window, replacement, extend)
            }
        }
    }
    cancelling?.let { job ->
        AlertDialog(
            onDismissRequest = { cancelling = null }, title = { Text(stringResource(R.string.printer_cancel_schedule_title)) },
            text = { Text(stringResource(R.string.printer_cancel_schedule_body, job.file.name)) },
            confirmButton = { TextButton(onClick = {
                app.cancellations.confirm(job)
                cancelling = null
            }) { Text(stringResource(R.string.printer_cancel_schedule)) } },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text(stringResource(R.string.printer_keep_schedule)) } },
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
        onDismissRequest = dismiss, title = { Text(stringResource(R.string.printer_schedule_settings)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Switch(allow, { allow = it }); Text(stringResource(R.string.printer_allow_scheduled_starts)) }
            Text(stringResource(R.string.printer_schedule_disable_hint))
            Text(stringResource(R.string.printer_schedule_offpeak_hint))
            OutlinedTextField(start, { start = it }, label = { Text(stringResource(R.string.printer_offpeak_start)) }, singleLine = true)
            OutlinedTextField(end, { end = it }, label = { Text(stringResource(R.string.printer_offpeak_end)) }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = { save(allow, rule) }, enabled = rule != null || (start.isBlank() && end.isBlank())) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.common_cancel)) } },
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
        onDismissRequest = dismiss, title = { Text(stringResource(R.string.printer_choose_print_file)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val loaded = files
            when {
                error -> Text(stringResource(R.string.printer_load_files_failed))
                loaded == null -> CircularProgressIndicator()
                loaded.isEmpty() -> Text(stringResource(R.string.printer_no_files_to_schedule))
                else -> {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.printer_find_file)) }, singleLine = true)
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(loaded.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) { file ->
                            TextButton(onClick = { select(file) }) { Text(file.name) }
                        }
                    }
                }
            }
        } },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.common_close)) } },
    )
}

@Composable
private fun ScheduleTimeDialog(
    printer: String, file: ScheduleFile, editing: ScheduledJob?, defaultWindow: LocalTimeWindow?, dismiss: () -> Unit,
    save: (ZonedDateTime, LocalTimeWindow?, Boolean) -> Unit,
) {
    val zone = remember { editing?.localStart()?.zone ?: ZoneId.systemDefault() }
    val initial = remember { editing?.localStart() ?: ZonedDateTime.now(zone).plusMinutes(5) }
    val window = editing?.window ?: defaultWindow
    var offPeak by remember { mutableStateOf(editing?.window != null) }
    var date by remember { mutableStateOf(initial.toLocalDate().toString()) }
    var time by remember { mutableStateOf(initial.format(timeFormat)) }
    val local = runCatching { LocalDate.parse(date).atTime(LocalTime.ofSecondOfDay(minute(time)!!.toLong() * 60)) }.getOrNull()
    val at = local?.takeIf { zone.rules.getValidOffsets(it).size == 1 }?.atZone(zone)
    val selected = window.takeIf { offPeak }
    val proposed = at?.let { startDeadline(it, selected) }
    var extend by remember(at, selected) { mutableStateOf(false) }
    val cutoff = if (editing != null && !extend && proposed != null) minOf(editing.deadline, proposed) else proposed
    val valid = at != null && at.isAfter(ZonedDateTime.now(zone)) && cutoff != null && at.toInstant().toEpochMilli() < cutoff
    fun formatted(value: Long) = Instant.ofEpochMilli(value).atZone(zone).format(dateTimeFormat)
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(if (editing == null) stringResource(R.string.printer_confirm_scheduled_start) else stringResource(R.string.printer_confirm_new_start)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.printer_schedule_file_on_printer, file.name, printer))
            Text(stringResource(R.string.printer_schedule_time_body))
            if (window != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(offPeak, { checked ->
                    offPeak = checked
                    if (checked) {
                        val next = nextOffPeak(ZonedDateTime.now(zone).plusMinutes(2).withSecond(0).withNano(0), window)
                        date = next.toLocalDate().toString()
                        time = next.format(timeFormat)
                    }
                })
                Text(stringResource(R.string.printer_offpeak_window, timeText(window.startMinuteOfDay), timeText(window.endMinuteOfDay)))
            }
            OutlinedTextField(date, { date = it }, label = { Text(stringResource(R.string.printer_date_label)) }, singleLine = true)
            OutlinedTextField(time, { time = it }, label = { Text(stringResource(R.string.printer_time_label)) }, singleLine = true)
            Text(zone.id)
            if (editing != null && proposed != null && proposed > editing.deadline) {
                Row {
                    Checkbox(extend, { extend = it })
                    Text(stringResource(R.string.schedule_extend, formatted(editing.deadline), formatted(proposed)))
                }
            }
            if (cutoff != null) Text(stringResource(R.string.schedule_cutoff, formatted(cutoff)))
            if (!valid) Text(if (offPeak) stringResource(R.string.printer_choose_future_time_offpeak) else stringResource(R.string.printer_choose_future_time))
        } },
        confirmButton = { TextButton(onClick = { at?.let { save(it, selected, extend) } }, enabled = valid) { Text(stringResource(R.string.printer_confirm_schedule)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.common_back)) } },
    )
}
