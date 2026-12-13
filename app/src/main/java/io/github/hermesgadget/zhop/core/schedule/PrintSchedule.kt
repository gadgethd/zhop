package io.github.hermesgadget.zhop.core.schedule

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.PrintSchedule
import io.github.hermesgadget.zhop.core.model.PrintScheduleState
import io.github.hermesgadget.zhop.core.model.PrintScheduleState.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

internal fun DriverType.supportsSchedule() = this == DriverType.MOONRAKER || this == DriverType.BAMBUDDY

@Serializable
internal data class ScheduleFile(val id: String, val name: String, val path: String?, val version: String)

@Serializable
internal data class ScheduledJob(
    val schedule: PrintSchedule,
    val token: String,
    val target: String,
    val file: ScheduleFile,
    val deadline: Long,
    val window: LocalTimeWindow? = null,
) {
    val pending get() = schedule.state == SCHEDULED || schedule.state == WAITING
}

internal fun startDeadline(at: ZonedDateTime, window: LocalTimeWindow?): Long? {
    val grace = at.toInstant().toEpochMilli() + 30 * 60_000L
    if (window == null) return grace
    val end = offPeakEnd(at, window) ?: return null
    return minOf(grace, end.toInstant().toEpochMilli())
}

internal class ScheduleStore(private val prefs: DataStore<Preferences>) {
    private val key = stringPreferencesKey("schedules_v1")
    private fun decode(data: Preferences): List<ScheduledJob> = data[key]?.let(Json::decodeFromString) ?: emptyList()
    val jobs = prefs.data.map(::decode)
    suspend fun get(id: String) = jobs.first().find { it.schedule.id == id }
    suspend fun all() = jobs.first()

    suspend fun put(job: ScheduledJob) {
        prefs.edit { data ->
            val others = decode(data).filterNot { it.schedule.id == job.schedule.id }
            val terminal = others.filterNot { it.pending }.sortedByDescending { it.schedule.updatedAtEpochMillis }
            data[key] = Json.encodeToString(others.filter { it.pending } + terminal.take(99) + job)
        }
    }
}

internal enum class Execution { DONE, RETRY }

internal class PrintScheduler(
    private val store: ScheduleStore,
    private val enqueue: suspend (token: String, at: Long) -> Unit,
    private val enabled: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val prepare: suspend (ScheduledJob) -> (suspend () -> Unit)?,
) {
    private val mutations = Mutex()
    private val executions = Mutex()
    val jobs = store.jobs

    suspend fun save(
        printerId: String, target: String, file: ScheduleFile, at: Long, zone: ZoneId,
        window: LocalTimeWindow?, replacing: ScheduledJob? = null, allowExtension: Boolean = false,
    ): ScheduledJob = mutations.withLock {
        val time = now()
        require(at > time) { "Choose a future start time." }
        require(enabled()) { "Enable scheduled printing first." }
        val localStart = Instant.ofEpochMilli(at).atZone(zone)
        val proposed = requireNotNull(startDeadline(localStart, window)) { "Choose a time inside the off-peak window." }
        val previous = replacing?.let { requireNotNull(current(it)) { "This print can no longer be edited." } }
        require(previous == null || previous.schedule.printerId == printerId)
        // Older records have no rule. Never infer one from today's settings or widen a saved limit.
        val deadline = if (previous != null && !allowExtension) minOf(proposed, previous.deadline) else proposed
        require(at < deadline) { "Confirm the later cutoff before moving this print." }
        val job = ScheduledJob(
            PrintSchedule(
                id = replacing?.schedule?.id ?: UUID.randomUUID().toString(), printerId = printerId,
                fileId = file.id, filePath = file.path, requestedAtEpochMillis = at, requestedZoneId = zone.id,
                createdAtEpochMillis = replacing?.schedule?.createdAtEpochMillis ?: time, updatedAtEpochMillis = time,
            ),
            UUID.randomUUID().toString(), target, file, deadline, window,
        )
        // Commit WorkManager first. An orphan request after a process death has no matching authorization.
        // The same mutex keeps a worker in this process from checking the token before the store commits.
        enqueue(job.token, at)
        store.put(job)
        job
    }

    suspend fun changeEnabled(enable: Boolean, persist: suspend () -> Unit) = mutations.withLock {
        if (!enable) {
            store.all().filter { it.pending }.forEach { store.put(updated(it, CANCELLED)) }
        }
        persist()
    }

    suspend fun cancel(job: ScheduledJob): Boolean = mutations.withLock {
        val current = current(job) ?: return@withLock false
        store.put(updated(current, CANCELLED))
        true
    }

    suspend fun run(token: String, attempt: Int): Execution = executions.withLock {
        val job = mutations.withLock { store.all().find { it.token == token && it.pending } }
            ?: return@withLock Execution.DONE
        if (now() < job.schedule.requestedAtEpochMillis) return@withLock waitOrFail(job, attempt, "Start time has not arrived.")
        if (now() >= job.deadline) return@withLock fail(job, "The start window was missed.")
        if (!enabled()) return@withLock fail(job, "Scheduled printing is off.")

        val dispatch = try { prepare(job) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        if (dispatch == null) return@withLock waitOrFail(job, attempt, "Printer, file or empty queue could not be verified.")

        val claimed = mutations.withLock claim@{
            val current = current(job) ?: return@claim null
            if (!enabled() || now() !in current.schedule.requestedAtEpochMillis until current.deadline) {
                store.put(updated(current, FAILED, "The start is no longer authorized for this time."))
                return@claim null
            }
            // A crash, timeout or ambiguous reply after this point must never replay either POST.
            updated(current, UNCONFIRMED, "Check the printer and its queue before scheduling again.", now())
                .also { store.put(it) }
        } ?: return@withLock Execution.DONE
        try {
            dispatch()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withLock Execution.DONE
        }
        mutations.withLock { store.put(updated(claimed, STARTED)) }
        Execution.DONE
    }

    private suspend fun current(job: ScheduledJob) =
        store.get(job.schedule.id)?.takeIf { it.token == job.token && it.pending }

    private suspend fun fail(job: ScheduledJob, reason: String): Execution = mutations.withLock {
        current(job)?.let { store.put(updated(it, FAILED, reason)) }
        Execution.DONE
    }

    private suspend fun waitOrFail(job: ScheduledJob, attempt: Int, reason: String): Execution = mutations.withLock {
        val current = current(job) ?: return@withLock Execution.DONE
        val retry = attempt < 3 && now() < current.deadline
        store.put(updated(current, if (retry) WAITING else FAILED, reason, now()))
        if (retry) Execution.RETRY else Execution.DONE
    }

    private fun updated(job: ScheduledJob, state: PrintScheduleState, error: String? = null,
                        attemptedAt: Long? = job.schedule.lastAttemptAtEpochMillis) = job.copy(
        schedule = job.schedule.copy(state = state, lastError = error, lastAttemptAtEpochMillis = attemptedAt,
            updatedAtEpochMillis = now()),
    )
}

private fun LocalDate.atMinute(minute: Int, zone: ZoneId) = atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone)

internal fun offPeakEnd(at: ZonedDateTime, window: LocalTimeWindow): ZonedDateTime? {
    val today = at.toLocalDate()
    for (day in listOf(today.minusDays(1), today)) {
        val start = day.atMinute(window.startMinuteOfDay, at.zone)
        val endDay = if (window.endMinuteOfDay < window.startMinuteOfDay) day.plusDays(1) else day
        val end = endDay.atMinute(window.endMinuteOfDay, at.zone)
        if (!at.isBefore(start) && at.isBefore(end)) return end
    }
    return null
}

internal fun nextOffPeak(at: ZonedDateTime, window: LocalTimeWindow): ZonedDateTime =
    if (offPeakEnd(at, window) != null) at else at.toLocalDate().atMinute(window.startMinuteOfDay, at.zone)
        .let { if (it.isAfter(at)) it else at.toLocalDate().plusDays(1).atMinute(window.startMinuteOfDay, at.zone) }
