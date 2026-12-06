package io.github.hermesgadget.zhop.core.preflight

import io.github.hermesgadget.zhop.core.gcode.DocumentMetadata
import io.github.hermesgadget.zhop.core.model.*
import org.junit.Assert.*
import org.junit.Test

class PrintPreflightTest {
    private val profile = PrinterProfile("a", "Fixture", DriverType.BAMBU_LAN, "https://printer.invalid")
    private val pla = AmsTray(0, null, "pla", 40)
    private val petg = AmsTray(1, null, "PETG", 60)
    private val printer = PrinterSnapshot("a", ConnectionStatus.ONLINE, PrinterState.IDLE,
        ams = listOf(AmsUnit(0, trays = listOf(pla, petg))))
    private val file = PrintFile("test", "part.gcode.3mf")
    private val m = PrintMetadata(materials = setOf("PLA", "petg"), nozzleDiameterMm = 0.4,
        nozzleTemperaturesC = setOf(215, 245), bedTemperatureC = 65, filamentGrams = 23.5, layerCount = 20)

    @Test fun `known compatible nozzle and all materials are ready`() {
        assertEquals(PrintReadiness.READY, check().status)
    }

    @Test fun `one missing material or a known nozzle mismatch requires review`() {
        val result = check(snap = printer.copy(ams = listOf(AmsUnit(0, trays = listOf(pla)))), diameter = 0.6)
        assertEquals(PrintReadiness.WARNING, result.status)
        assertTrue(result.reasons.any { it.contains("PETG", ignoreCase = true) })
        assertTrue(result.reasons.any { it.contains("0.6") })
    }

    @Test fun `busy or invalid file blocks start`() {
        assertEquals(PrintReadiness.BLOCKED, check(snap = printer.copy(state = PrinterState.PAUSED)).status)
        assertEquals(PrintReadiness.BLOCKED, check(document = DocumentMetadata(issue = DocumentMetadata.Issue.INVALID_FILE)).status)
        assertEquals(PrintReadiness.BLOCKED, check(selected = null).status)
    }

    @Test fun `no verified requirements stays unknown`() {
        assertEquals(PrintReadiness.UNKNOWN, check(document = DocumentMetadata(), diameter = null).status)
    }

    @Test fun `online unknown machine state is not labeled ready`() {
        assertEquals(PrintReadiness.WARNING, check(snap = printer.copy(state = PrinterState.UNKNOWN)).status)
    }

    @Test fun `missing optional metadata warns even when material matches`() {
        val result = check(document = DocumentMetadata(PrintMetadata(materials = setOf("PLA"))))
        assertEquals(PrintReadiness.WARNING, result.status)
    }

    @Test fun `turning AMS off does not use its trays as evidence`() {
        assertEquals(PrintReadiness.WARNING, check(useAms = false).status)
    }

    @Test fun `all matching AMS trays below shared threshold warn but an unknown tray stays unknown`() {
        val low = printer.copy(ams = listOf(AmsUnit(0, trays = listOf(pla.copy(remainingPercent = 10), petg))))
        assertTrue(check(snap = low, threshold = 10).reasons.any { it.contains("10%") })
        val unknown = low.copy(ams = listOf(AmsUnit(0, trays = listOf(pla.copy(remainingPercent = null), petg))))
        val result = check(snap = unknown, threshold = 10)
        assertEquals(PrintReadiness.WARNING, result.status)
        assertTrue(result.reasons.any { it.contains("unknown", ignoreCase = true) })
    }

    @Test fun `Spoolman inventory cannot prove what is loaded`() {
        val result = check(selected = profile.copy(driver = DriverType.MOONRAKER), spoolman = SpoolmanStatus(
            enabled = true, connected = true, spools = listOf(Spool("1", "PLA", "PLA", remainingWeight = 1f)),
        ))
        assertEquals(PrintReadiness.WARNING, result.status)
        assertTrue(result.reasons.any { it.contains("Spoolman") })
    }

    @Test fun `Bambuddy display names do not need a file extension`() {
        val report = PrintPreflight.evaluate(PrintFile("42", "My bracket"),
            profile.copy(driver = DriverType.BAMBUDDY), printer)
        assertEquals(PrintReadiness.UNKNOWN, report.status)
    }

    private fun check(
        selected: PrinterProfile? = profile,
        snap: PrinterSnapshot = printer,
        document: DocumentMetadata = DocumentMetadata(m),
        diameter: Double? = 0.4,
        useAms: Boolean = true,
        threshold: Int? = null,
        spoolman: SpoolmanStatus = SpoolmanStatus(),
    ) = PrintPreflight.evaluate(
        if (selected?.driver == DriverType.MOONRAKER) file.copy(name = "part.gcode") else file,
        selected, snap, document, StartOptions(useAms = useAms), diameter, spoolman, threshold,
    )
}
