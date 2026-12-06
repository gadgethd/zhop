package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BambuddyMapperTest {
    private val profile = PrinterProfile(
        id = "multi-mini",
        name = "Multi-Mini",
        driver = DriverType.BAMBUDDY,
        baseUrl = "http://192.0.2.20:8000",
    )

    @Test
    fun mapsRunningBambuStatus() {
        val status = Json.parseToJsonElement(
            """
            {
              "connected": true,
              "state": "RUNNING",
              "current_print": "battery_caddy.gcode.3mf",
              "subtask_name": "Battery caddy",
              "progress": 55.0,
              "remaining_time": 42,
              "layer_num": 33,
              "total_layers": 64,
              "temperatures": {"bed": 60.0, "bed_target": 60.0, "nozzle": 210.0, "nozzle_target": 215.0},
              "ams": [{"id": 0, "humidity": 5, "temp": 24.0, "tray": [
                {"id": 0, "tray_color": "0086D6FF", "tray_type": "PLA", "remain": 80, "exists": true}
              ]}],
              "hms_errors": [],
              "speed_level": 2,
              "chamber_light": true
            }
            """.trimIndent(),
        ).jsonObject

        val snapshot = BambuddyMapper.map(profile, status, cameraUrl = "http://camera")
        assertEquals(PrinterState.PRINTING, snapshot.state)
        assertEquals(0, snapshot.cameraRotation)
        assertEquals("Battery caddy", snapshot.job?.displayName)
        assertEquals(0.55f, snapshot.job?.progress ?: 0f, 0.001f)
        assertEquals(33, snapshot.job?.layer)
        assertEquals(2520L, snapshot.job?.remainingSeconds)
        assertEquals(100, snapshot.speedPercent)
        assertEquals(true, snapshot.lightOn)
        assertEquals(2, snapshot.temperatures.size)
        assertEquals(1, snapshot.ams.size)
        assertEquals("PLA", snapshot.ams[0].trays[0].material)
        assertEquals(80, snapshot.ams[0].trays[0].remainingPercent)
    }

    @Test
    fun disconnectedMapsOffline() {
        val status = Json.parseToJsonElement("""{"connected": false, "state": "IDLE"}""").jsonObject
        val snapshot = BambuddyMapper.map(profile, status, "http://camera")
        assertEquals(PrinterState.OFFLINE, snapshot.state)
        assertTrue(!snapshot.isOnline)
        assertEquals(null, snapshot.cameraUrl)
    }

    @Test
    fun hmsErrorsBecomeMessages() {
        val status = Json.parseToJsonElement(
            """{"connected": true, "state": "FAILED", "hms_errors": [{"code": "12FF8007", "severity": "error", "module": 18}]}""",
        ).jsonObject
        val snapshot = BambuddyMapper.map(profile, status, null)
        assertEquals(PrinterState.FAILED, snapshot.state)
        assertEquals(1, snapshot.messages.size)
        assertEquals("HMS 12FF8007", snapshot.messages[0].title)
    }
}
