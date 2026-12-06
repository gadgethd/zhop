package io.github.hermesgadget.zhop.widget

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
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
            ),
            snapshots = mapOf(
                "bambu-finished" to snapshot("bambu-finished", PrinterState.FINISHED),
                "bambu-printing" to snapshot("bambu-printing", PrinterState.PRINTING, progress = 0.61f),
                "klipper" to snapshot("klipper", PrinterState.PAUSED),
            ),
        )

        assertEquals(listOf("bambu-printing", "klipper"), state.activePrinters().map { it.id })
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
