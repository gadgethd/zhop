package io.github.hermesgadget.zhop.driver.bambu

import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BambuLanMapperTest {
    private val profile = PrinterProfile(
        id = "a1",
        name = "A1 Mini",
        driver = DriverType.BAMBU_LAN,
        baseUrl = "http://192.0.2.11",
    )

    private val running = Json.parseToJsonElement(
        """
        {
          "gcode_state": "RUNNING",
          "gcode_file": "test_dragon.3mf",
          "subtask_name": "0.2mm layer",
          "mc_percent": 42,
          "layer_num": 88,
          "total_layer_num": 210,
          "mc_remaining_time": 72,
          "nozzle_temper": 215.0,
          "nozzle_target_temper": 220.0,
          "bed_temper": 60.0,
          "bed_target_temper": 60.0,
          "chamber_temper": 5.0,
          "spd_lvl": 2,
          "cooling_fan_speed": "128",
          "lights_report": [{"node": "chamber_light", "mode": "on"}],
          "print_error": 0,
          "hms": [],
          "ams": {
            "ams": [{
              "id": "0",
              "humidity": "5",
              "temp": "24.0",
              "tray": [{
                "id": "0",
                "tray_type": "PLA",
                "tray_color": "0086D6FF",
                "remain": 87
              }]
            }]
          }
        }
        """.trimIndent(),
    ).jsonObject

    @Test
    fun mapsRunningJobTemperaturesAndLight() {
        val snapshot = BambuLanMapper.map(profile, running)
        assertEquals(PrinterState.PRINTING, snapshot.state)
        assertEquals("test_dragon.3mf", snapshot.job?.filename)
        assertEquals(0.42f, snapshot.job?.progress ?: 0f, 0.001f)
        assertEquals(88, snapshot.job?.layer)
        assertEquals(210, snapshot.job?.totalLayers)
        assertEquals(72 * 60L, snapshot.job?.remainingSeconds)
        assertEquals(100, snapshot.speedPercent)
        assertEquals(50, snapshot.fanPercent)
        assertEquals(true, snapshot.lightOn)
        assertEquals(2, snapshot.temperatures.size)
        assertEquals(0xFF0086D6L, snapshot.ams.single().trays.single().colorArgb)
        assertEquals("PLA", snapshot.ams.single().trays.single().material)
        assertEquals(87, snapshot.ams.single().trays.single().remainingPercent)
    }

    @Test
    fun mergeKeepsFieldsOmittedByAnIncrementalReport() {
        val update = Json.parseToJsonElement(
            """{"mc_percent": 55, "gcode_state": "PAUSE"}""",
        ).jsonObject
        val merged = BambuLanMapper.merge(running, update)
        val snapshot = BambuLanMapper.map(profile, merged)
        assertEquals(PrinterState.PAUSED, snapshot.state)
        assertEquals(0.55f, snapshot.job?.progress ?: 0f, 0.001f)
        assertEquals("test_dragon.3mf", snapshot.job?.filename)
        assertEquals(88, snapshot.job?.layer)
    }

    @Test
    fun failedStateSurfacesAnError() {
        val failed = Json.parseToJsonElement(
            """{"gcode_state":"FAILED","fail_reason":"Thermal runaway","gcode_file":"part.3mf"}""",
        ).jsonObject
        val snapshot = BambuLanMapper.map(profile, failed)
        assertEquals(PrinterState.FAILED, snapshot.state)
        assertTrue(snapshot.messages.any { it.severity.name == "ERROR" })
    }

    @Test
    fun amsColorsAreConvertedFromRgbaToArgb() {
        val snapshot = BambuLanMapper.map(profile, running)
        assertEquals(0xFF0086D6L, snapshot.ams.single().trays.single().colorArgb)
    }

    @Test
    fun capabilitiesIncludeMotorsOff() {
        assertTrue(Capability.MOTORS_OFF in BambuLanMapper.capabilities)
    }
}
