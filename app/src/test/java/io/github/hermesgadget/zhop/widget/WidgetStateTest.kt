package io.github.hermesgadget.zhop.widget

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetStateTest {
    private fun profile(
        id: String,
        name: String,
        order: Int = 0,
        driver: DriverType = DriverType.MOONRAKER,
    ) = PrinterProfile(
        id = id,
        name = name,
        driver = driver,
        baseUrl = "http://printer.local:7125",
        sortOrder = order,
    )

    private fun snapshot(
        id: String,
        state: PrinterState,
        progress: Float? = null,
        nozzle: Float = 0f,
        bed: Float = 0f,
        remaining: Long? = null,
    ) = PrinterSnapshot(
        printerId = id,
        connection = ConnectionStatus.ONLINE,
        state = state,
        job = PrintJob(
            filename = "$id.gcode",
            progress = progress,
            remainingSeconds = remaining,
        ),
        temperatures = listOf(
            Temperature("Nozzle", nozzle, nozzle),
            Temperature("Bed", bed, bed),
        ),
    )

    @Test
    fun `prefers printing printer over paused and idle`() {
        val state = WidgetState.from(
            profiles = listOf(profile("paused", "Paused", 0), profile("printing", "Printing", 1)),
            snapshots = mapOf(
                "paused" to snapshot("paused", PrinterState.PAUSED),
                "printing" to snapshot("printing", PrinterState.PRINTING, progress = 0.42f),
            ),
        )

        assertEquals("printing", state.active()?.id)
        assertEquals(42, state.active()?.progress)
    }

    @Test
    fun `maps temperatures and job details`() {
        val state = WidgetState.from(
            profiles = listOf(profile("voron", "Voron")),
            snapshots = mapOf(
                "voron" to snapshot(
                    "voron",
                    PrinterState.PRINTING,
                    progress = 0.73f,
                    nozzle = 214.6f,
                    bed = 59.7f,
                    remaining = 3_900,
                ),
            ),
        )

        val printer = state.active()
        assertEquals("Voron", printer?.name)
        assertEquals(73, printer?.progress)
        assertEquals(214, printer?.nozzle)
        assertEquals(59, printer?.bed)
        assertEquals(3_900L, printer?.remainingSeconds)
        assertEquals("voron.gcode", printer?.fileName)
    }

    @Test
    fun `active widget keeps every running printer, not just the first`() {
        val state = WidgetState.from(
            profiles = listOf(
                profile("bambu-finished", "Multi-Mini", 0, DriverType.BAMBUDDY),
                profile("bambu-printing", "Regular-Mini", 1, DriverType.BAMBUDDY),
                profile("klipper", "Voron", 2),
                profile("paused", "Paused printer", 3),
            ),
            snapshots = mapOf(
                "bambu-finished" to snapshot("bambu-finished", PrinterState.FINISHED),
                "bambu-printing" to snapshot("bambu-printing", PrinterState.PRINTING, progress = 0.61f),
                "klipper" to snapshot("klipper", PrinterState.PRINTING, progress = 0.24f),
                "paused" to snapshot("paused", PrinterState.PAUSED),
            ),
        )

        assertEquals(listOf("bambu-printing", "klipper", "paused"), state.activePrinters().map { it.id })
    }

    @Test
    fun `binding never substitutes another printer and recovers when the selected row arrives`() {
        val a = profile("a", "A")
        val b = profile("b", "B")
        val partial = WidgetState.from(listOf(a), emptyMap()).presentation(1_000L)
        assertEquals(PrinterBinding.Choose, partial.binding(null, listOf(a, b)))
        assertEquals(PrinterBinding.Waiting, partial.binding(b.id, listOf(a, b)))
        assertEquals(PrinterBinding.Unavailable, partial.binding(b.id, listOf(a)))

        val complete = WidgetState.from(listOf(a, b), emptyMap()).presentation(1_000L)
        assertEquals("a", (complete.binding(a.id, listOf(a, b)) as PrinterBinding.Bound).printer.id)
        assertEquals("b", (complete.binding(b.id, listOf(a, b)) as PrinterBinding.Bound).printer.id)
        assertEquals(PrinterBinding.Unavailable, complete.binding(b.id, listOf(a, b.copy(visible = false))))
    }

    @Test
    fun `only contact time keeps jobs live, including when the cache was just rewritten`() {
        val now = 600_000L
        val state = WidgetState.from(
            listOf(profile("old", "Old"), profile("legacy", "Legacy"), profile("live", "Live")),
            mapOf(
                "old" to snapshot("old", PrinterState.PRINTING, 0.42f).copy(lastSeenAt = 1_000L),
                "legacy" to snapshot("legacy", PrinterState.PRINTING, 0.42f).copy(updatedAt = now),
                "live" to snapshot("live", PrinterState.PRINTING, 0.73f).copy(lastSeenAt = now - 1_000),
            ),
        ).copy(updatedAt = now)
        val display = state.presentation(now)
        assertEquals(listOf("live"), display.activePrinters.map { it.id })
        assertEquals(listOf(WidgetStatus.STALE, WidgetStatus.STALE, WidgetStatus.PRINTING),
            display.printers.map { it.displayStatus })
        assertEquals(1_000L, display.printers.first().lastSeenAt)
        assertEquals(PrinterState.PRINTING, display.printers.first().printerState)
        assertNull(display.printers.first().progress)
        assertEquals(emptyList<String>(), state.presentation(now + 600_000).activePrinters.map { it.id })
    }

    @Test
    fun `no data, connecting, failure and offline are not idle`() {
        val now = 600_000L
        val state = WidgetState.from(
            listOf("idle", "failed", "unknown", "connecting", "offline", "auth").map { profile(it, it) },
            mapOf(
                "idle" to snapshot("idle", PrinterState.IDLE).copy(updatedAt = 1L, lastSeenAt = now),
                "failed" to snapshot("failed", PrinterState.FAILED).copy(lastSeenAt = now),
                "unknown" to snapshot("unknown", PrinterState.UNKNOWN).copy(lastSeenAt = now),
                "offline" to snapshot("offline", PrinterState.PRINTING).copy(connection = ConnectionStatus.OFFLINE),
                "auth" to snapshot("auth", PrinterState.IDLE).copy(connection = ConnectionStatus.AUTH_ERROR),
            ),
        )
        val display = state.presentation(now)
        assertEquals(listOf(WidgetStatus.IDLE, WidgetStatus.FAILED, WidgetStatus.UNKNOWN,
            WidgetStatus.CONNECTING, WidgetStatus.OFFLINE, WidgetStatus.AUTH_ERROR),
            display.printers.map { it.displayStatus })
        assertEquals("Printers need attention", display.headline)
        assertEquals(false, display.tile.active)
        assertEquals(false, display.tile.description.contains("All printers idle"))
        assertEquals(WidgetStatus.PERMISSION_DENIED, state.presentation(now, localNetworkAllowed = false)
            .printers.first().displayStatus)
    }

    @Test
    fun `paused job is called paused in both tile labels`() {
        val now = 600_000L
        val state = WidgetState.from(
            listOf(profile("p", "Printer")),
            mapOf("p" to snapshot("p", PrinterState.PAUSED, 0.3f).copy(lastSeenAt = now)),
        ).presentation(now)
        assertEquals("Printer · Paused · 30%", state.tile.subtitle)
        assertEquals("Printer · Paused · 30%", state.tile.description)
        assertEquals(true, state.tile.active)
    }

    @Test
    fun `a single collector receives progress and finish from later cache publications`() = runTest {
        val now = 600_000L
        val profile = profile("p", "Printer")
        val cache = flow {
            for ((state, progress) in listOf(
                PrinterState.PRINTING to 0.25f, PrinterState.PRINTING to 0.50f, PrinterState.FINISHED to 1f,
            )) {
                emit(WidgetState.from(listOf(profile), mapOf(
                    profile.id to snapshot(profile.id, state, progress).copy(lastSeenAt = now),
                )))
                delay(1.seconds)
            }
        }
        val emissions = cache.presentations(flow { emit(Unit) }, { now }, { true }).toList()
        assertEquals(listOf(25, 50, null), emissions.map { it.activePrinters.singleOrNull()?.progress })
        assertEquals("Nothing printing", emissions.last().noActiveHeadline)
    }

    @Test
    fun `clock ticks expire a job without a new cache publication`() = runTest {
        val now = 600_000L
        val profile = profile("p", "Printer")
        val cache = flow {
            emit(WidgetState.from(listOf(profile), mapOf(
                profile.id to snapshot(profile.id, PrinterState.PRINTING, 0.5f).copy(lastSeenAt = now),
            )))
        }
        var currentTime = now + CONTACT_MAX_AGE_MS - 1
        val ticks = flow {
            emit(Unit)
            delay(1.seconds)
            currentTime++
            emit(Unit)
        }
        val statuses = cache.presentations(ticks, { currentTime }, { true }).take(2).toList()
            .map { it.printers.single().displayStatus }
        assertEquals(listOf(WidgetStatus.PRINTING, WidgetStatus.STALE), statuses)
    }

    @Test
    fun `permission changes suppress then restore a fresh job without a cache rewrite`() = runTest {
        val now = 600_000L
        val printer = profile("p", "Printer")
        val state = WidgetState.from(listOf(printer), mapOf(
            printer.id to snapshot(printer.id, PrinterState.PRINTING, progress = 0.5f).copy(lastSeenAt = now),
        ))
        var allowed = true
        val ticks = flow {
            emit(Unit)
            delay(1.seconds)
            allowed = false
            emit(Unit)
            delay(1.seconds)
            allowed = true
            emit(Unit)
        }
        val views = flowOf(state).presentations(ticks, { now }, { allowed }).toList()

        assertEquals(listOf(true, false, true), views.map { it.tile.active })
        assertEquals(listOf(50, null, 50), views.map { it.printers.single().progress })
        assertEquals(WidgetStatus.PERMISSION_DENIED, views[1].printers.single().displayStatus)
        assertEquals("Allow local network", views[1].tile.subtitle)
        assertEquals("Printer · Printing · 50%", views[2].tile.subtitle)
    }

    @Test
    fun `contact in the future after a clock correction is not fresh`() {
        val now = 600_000L
        val printer = profile("p", "Printer")
        val contact = snapshot("p", PrinterState.PRINTING, 0.5f, nozzle = 210f, remaining = 300)
            .copy(lastSeenAt = now + 1)
        val display = WidgetState.from(listOf(printer), mapOf("p" to contact)).presentation(now)
        val row = display.printers.single()

        assertEquals(WidgetStatus.STALE, row.displayStatus)
        assertEquals(PrinterState.PRINTING, row.printerState)
        assertEquals(now + 1, row.lastSeenAt)
        assertNull(row.fileName)
        assertNull(row.nozzle)
        assertNull(row.remainingSeconds)
        assertEquals(false, display.tile.active)
    }

    @Test
    fun `cache from before contact timestamps is readable but is not live`() {
        val state = Json.decodeFromString<WidgetState>(
            """{"printers":[{"id":"p","name":"Printer","state":"PRINTING","connection":"ONLINE","progress":40,"updatedAt":600000}],"updatedAt":600000}""",
        )
        assertNull(state.printers.single().lastSeenAt)
        assertEquals(WidgetStatus.STALE, state.presentation(600_000L).printers.single().displayStatus)
        assertEquals(emptyList<WidgetPrinter>(), state.presentation(600_000L).activePrinters)
    }

    @Test
    fun `missing snapshot stays unknown instead of fabricating offline`() {
        val state = WidgetState.from(
            profiles = listOf(profile("missing", "Missing")),
            snapshots = emptyMap(),
        )

        assertEquals(1, state.printers.size)
        assertEquals(PrinterState.UNKNOWN, state.printers.single().printerState)
        assertNull(state.active())
    }
}
