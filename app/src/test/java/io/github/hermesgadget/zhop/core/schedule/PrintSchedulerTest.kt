package io.github.hermesgadget.zhop.core.schedule

import io.github.hermesgadget.zhop.core.model.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class PrintSchedulerTest {
    private val initial = Instant.parse("2026-01-02T12:00:00Z").toEpochMilli()
    private var now = initial
    private val store = ScheduleStore(testPreferences())
    private val file = ScheduleFile("test.gcode", "test.gcode", "test.gcode", "version1")
    @Test fun `edit without approval cannot extend a stored cutoff`() = runTest {
        val original = create(LocalTimeWindow(720, 725))
        val saved = store.get(original.schedule.id)!!
        val edited = scheduler().save("p1", target, file, initial + 60_000, ZoneOffset.UTC, null, saved)
        assertEquals(original.deadline, edited.deadline)
        now = original.deadline
        scheduler().run(edited.token, 0)
        assertEquals(0, writes)
    }

    @Test fun `off peak rule survives reload and extension requires consent`() = runTest {
        val rule = LocalTimeWindow(720, 725)
        val original = create(rule)
        val saved = store.get(original.schedule.id)!!
        assertEquals(rule, saved.window)
        val same = scheduler().save("p1", target, file, initial + 60_000, ZoneOffset.UTC, saved.window, saved)
        assertEquals(original.deadline, same.deadline)
        val extended = scheduler().save("p1", target, file, initial + 60_000, ZoneOffset.UTC, null, same, allowExtension = true)
        assertTrue(extended.deadline > original.deadline)
        assertNull(extended.window)
    }

    @Test fun `leaving Jobs while the scheduler lock is held does not revoke cancellation`() = runTest {
        val job = create()
        val scheduler = scheduler()
        val locked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        launch { scheduler.changeEnabled(true) { locked.complete(Unit); release.await() } }
        locked.await()
        val coordinator = ScheduleCancellations(backgroundScope, scheduler::cancel)
        val tab = launch {
            coordinator.confirm(job)
            awaitCancellation()
        }
        coordinator.states.first { it["p1"]?.status == CancelStatus.SAVING }
        tab.cancelAndJoin()
        release.complete(Unit)
        coordinator.states.first { it["p1"]?.status == CancelStatus.COMMITTED }
        assertEquals(PrintScheduleState.CANCELLED, store.get(job.schedule.id)?.schedule?.state)
        now += 60_000
        scheduler.run(job.token, 0)
        assertEquals(0, writes)
    }

    @Test fun `claimed job and failed write produce distinct cancellation warnings`() = runTest {
        val job = create()
        now += 60_000
        scheduler().run(job.token, 0)
        val claimed = ScheduleCancellations(backgroundScope, scheduler()::cancel)
        claimed.confirm(job)
        assertEquals(CancelStatus.NO_LONGER_PENDING, claimed.states.value["p1"]?.status)
        val failed = ScheduleCancellations(backgroundScope) { throw java.io.IOException() }
        failed.confirm(job)
        assertEquals(CancelStatus.WRITE_FAILED, failed.states.value["p1"]?.status)
    }

    private var writes = 0
    private var ready = true
    private var target = "printer-version"
    private var failWrite = false
    private var failEnqueue = false
    private var enabled = true
    private val queued = mutableListOf<Pair<String, Long>>()
    private fun scheduler() = PrintScheduler(
        store, enqueue = { token, at -> check(!failEnqueue); queued += token to at },
        enabled = { enabled }, now = { now },
        prepare = { if (ready && it.target == target) { suspend { writes++; check(!failWrite) } } else null },
    )
    private suspend fun create(window: LocalTimeWindow? = null) = scheduler().save(
        "p1", target, file, initial + 60_000, ZoneOffset.UTC, window,
    )

    @Test fun `early invocation waits and restarted scheduler runs only once`() = runTest {
        val job = create()
        assertEquals(job, store.get(job.schedule.id))
        assertEquals(Execution.RETRY, scheduler().run(job.token, 0))
        assertEquals(0, writes)
        now += 60_000
        assertEquals(Execution.DONE, scheduler().run(job.token, 0))
        scheduler().run(job.token, 1)
        assertEquals(1, writes)
        assertEquals(PrintScheduleState.STARTED, store.get(job.schedule.id)?.schedule?.state)
    }

    @Test fun `unknown queue write is terminal`() = runTest {
        val job = create()
        now += 60_000
        failWrite = true
        scheduler().run(job.token, 0)
        scheduler().run(job.token, 1)
        assertEquals(1, writes)
        assertEquals(PrintScheduleState.UNCONFIRMED, store.get(job.schedule.id)?.schedule?.state)
    }

    @Test fun `edit invalidates stale work and cancellation prevents replacement`() = runTest {
        val original = create()
        val edited = scheduler().save("p1", target, file, now + 120_000, ZoneOffset.UTC, null, original)
        scheduler().cancel(edited)
        now += 120_000
        scheduler().run(original.token, 0)
        scheduler().run(edited.token, 0)
        assertEquals(0, writes)
        assertEquals(PrintScheduleState.CANCELLED, store.get(original.schedule.id)?.schedule?.state)
    }

    @Test fun `failed edit enqueue keeps original authorization`() = runTest {
        val original = create()
        failEnqueue = true
        try {
            scheduler().save("p1", target, file, now + 120_000, ZoneOffset.UTC, null, original)
            fail("Expected enqueue failure")
        } catch (_: IllegalStateException) { }
        assertEquals(original, store.get(original.schedule.id))
    }

    @Test fun `busy or changed printer retry is bounded before mutation`() = runTest {
        val job = create()
        now += 60_000
        target = "different printer"
        assertEquals(Execution.RETRY, scheduler().run(job.token, 0))
        assertEquals(PrintScheduleState.WAITING, store.get(job.schedule.id)?.schedule?.state)
        assertEquals(Execution.DONE, scheduler().run(job.token, 3))
        assertEquals(PrintScheduleState.FAILED, store.get(job.schedule.id)?.schedule?.state)
        assertEquals(0, writes)
    }

    @Test fun `disabled and missed work cannot dispatch`() = runTest {
        val disabled = create()
        now += 60_000
        enabled = false
        scheduler().run(disabled.token, 0)
        assertEquals(PrintScheduleState.FAILED, store.get(disabled.schedule.id)?.schedule?.state)
        enabled = true
        now = initial
        val late = create()
        now += 32 * 60_000
        scheduler().run(late.token, 0)
        assertEquals(PrintScheduleState.FAILED, store.get(late.schedule.id)?.schedule?.state)
        assertEquals(0, writes)
    }

    @Test fun `overnight window ends at the selected morning not the next night`() {
        val window = LocalTimeWindow(23 * 60, 6 * 60)
        val date = LocalDate.of(2026, 1, 2)
        val zone = ZoneOffset.UTC
        val before = date.atTime(21, 0).atZone(zone)
        assertEquals(date.atTime(23, 0).atZone(zone), nextOffPeak(before, window))
        val during = date.plusDays(1).atTime(5, 0).atZone(zone)
        assertEquals(during, nextOffPeak(during, window))
        assertEquals(date.plusDays(1).atTime(6, 0).atZone(zone), offPeakEnd(during, window))
    }
}
