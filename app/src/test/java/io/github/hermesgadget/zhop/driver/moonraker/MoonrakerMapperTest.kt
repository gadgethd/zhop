package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonrakerMapperTest {
    private val profile = PrinterProfile(
        id = "voron",
        name = "Voron",
        driver = DriverType.MOONRAKER,
        baseUrl = "http://192.0.2.10:7125",
    )

    private val printing = Json.parseToJsonElement(
        """
        {
          "webhooks": {"state": "ready", "state_message": "Printer is ready"},
          "print_stats": {"state": "printing", "filename": "cube.gcode", "print_duration": 420.0, "filament_used": 900.0},
          "virtual_sdcard": {"progress": 0.42},
          "extruder": {"temperature": 210.0, "target": 215.0},
          "heater_bed": {"temperature": 60.0, "target": 60.0},
          "fan": {"speed": 0.5},
          "gcode_move": {"speed_factor": 1.2},
          "temperature_sensor chamber": {"temperature": 32.0}
        }
        """.trimIndent(),
    ).jsonObject

    @Test
    fun mapsPrintingStateAndJob() {
        val snapshot = MoonrakerMapper.map(profile, printing, cameraUrl = null)
        assertEquals(PrinterState.PRINTING, snapshot.state)
        assertEquals("cube.gcode", snapshot.job?.filename)
        assertEquals(0.42f, snapshot.job?.progress ?: 0f, 0.001f)
        assertEquals(420L, snapshot.job?.elapsedSeconds)
        assertEquals(50, snapshot.fanPercent)
        assertEquals(120, snapshot.speedPercent)
    }

    @Test
    fun mapsTemperaturesIncludingChamber() {
        val snapshot = MoonrakerMapper.map(profile, printing, cameraUrl = null)
        assertEquals(3, snapshot.temperatures.size)
        assertEquals("Chamber", snapshot.temperatures[2].label)
        assertEquals(32f, snapshot.temperatures[2].current, 0.01f)
    }

    @Test
    fun mergeAppliesDiffsWithoutLosingKeys() {
        val update = Json.parseToJsonElement(
            """{"print_stats": {"state": "paused"}, "virtual_sdcard": {"progress": 0.5}}""",
        ).jsonObject
        val merged = MoonrakerMapper.merge(printing, update)
        val snapshot = MoonrakerMapper.map(profile, merged, cameraUrl = null)
        assertEquals(PrinterState.PAUSED, snapshot.state)
        assertEquals(0.5f, snapshot.job?.progress ?: 0f, 0.001f)
        assertEquals("cube.gcode", snapshot.job?.filename)
    }

    @Test
    fun completeStateMapsToFinished() {
        val complete = Json.parseToJsonElement(
            """{"print_stats": {"state": "complete", "filename": "cube.gcode"}, "webhooks": {"state": "ready"}}""",
        ).jsonObject
        assertEquals(PrinterState.FINISHED, MoonrakerMapper.map(profile, complete, null).state)
    }

    @Test
    fun mapsDisplayStatusMessageWhenKlipperHasNoStateMessage() {
        val obj = Json.parseToJsonElement(
            """{"print_stats":{"state":"printing","filename":"cube.gcode"},"display_status":{"message":"Layer 12 of 40"}}""",
        ).jsonObject
        val snapshot = MoonrakerMapper.map(profile, obj, cameraUrl = null)
        assertEquals("Layer 12 of 40", snapshot.stateMessage)
    }

    @Test
    fun statusMessageIsInformationalNotAWarning() {
        val obj = Json.parseToJsonElement(
            """{"print_stats":{"state":"printing","filename":"cube.gcode","message":"Layer 12 of 40"},"virtual_sdcard":{"progress":0.3}}""",
        ).jsonObject
        val fine = MoonrakerMapper.map(profile, obj, cameraUrl = null)
        val message = fine.messages.single { it.title == "Printer message" }
        assertEquals(PrinterMessage.Severity.INFO, message.severity)
    }

    @Test
    fun errorStateStillCarriesAnErrorSeverity() {
        val obj = Json.parseToJsonElement(
            """{"print_stats":{"state":"error","filename":"cube.gcode","message":"Thermal runaway detected"},"webhooks":{"state":"ready"}}""",
        ).jsonObject
        val failed = MoonrakerMapper.map(profile, obj, cameraUrl = null)
        assertTrue(failed.messages.any { it.severity == PrinterMessage.Severity.ERROR })
    }

    @Test
    fun mapsExcludeObjectState() {
        val obj = Json.parseToJsonElement(
            """{"print_stats":{"state":"printing","filename":"cube.gcode"},"exclude_object":{"objects":[{"name":"Cube"},{"name":"Bracket"}],"excluded_objects":["Bracket"]}}""",
        ).jsonObject
        val snapshot = MoonrakerMapper.map(profile, obj, cameraUrl = null)
        assertEquals(2, snapshot.objects.size)
        assertTrue(snapshot.objects.first { it.name == "Bracket" }.excluded)
        assertTrue(!snapshot.objects.first { it.name == "Cube" }.excluded)
    }

    @Test
    fun capabilitiesIncludeConsoleAndMacros() {
        val caps = MoonrakerMapper.capabilities
        assertTrue(io.github.hermesgadget.zhop.core.model.Capability.CONSOLE in caps)
        assertTrue(io.github.hermesgadget.zhop.core.model.Capability.MACROS in caps)
    }
}
