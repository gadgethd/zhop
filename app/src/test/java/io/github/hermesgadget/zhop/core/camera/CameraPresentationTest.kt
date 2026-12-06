package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import org.junit.Assert.*
import org.junit.Test

class CameraPresentationTest {
    private val camera = WebcamConfig("cam", "Chamber", streamUrl = "http://127.0.0.1/stream?token=fixture", rotation = 270, flipV = true)
    private val snapshot = PrinterSnapshot(
        printerId = "p", connection = ConnectionStatus.ONLINE, state = PrinterState.PRINTING,
        job = PrintJob("cube.gcode"), webcams = listOf(camera),
        temperatures = listOf(Temperature("Chamber", 24f, 0f), Temperature("Bed", 59.6f, 60f), Temperature("Nozzle", 219.7f, 220f)),
    )

    @Test fun overlayIsOptionalAndDoesNotChangeCameraParameters() {
        assertEquals(null, snapshot.cameraTemperatureText(false))
        assertEquals("Nozzle 220 °C · Bed 60 °C", snapshot.cameraTemperatureText(true))
        assertEquals(camera, snapshot.cameraViews().single())
    }

    @Test fun missingOrInvalidTemperatureIsOmitted() {
        assertEquals("Bed 60 °C", snapshot.copy(temperatures = listOf(
            Temperature("Nozzle", Float.NaN, 220f), Temperature("Bed", 60f, 60f),
        )).cameraTemperatureText(true))
        assertNull(snapshot.copy(temperatures = emptyList()).cameraTemperatureText(true))
        assertNull(snapshot.copy(connection = ConnectionStatus.OFFLINE).cameraTemperatureText(true))
    }

    @Test fun fullscreenPrimaryUsesSameRetainedUrlsAndTransformsAsInlineCamera() {
        val secondary = WebcamConfig("back", "Rear", snapshotUrl = "http://127.0.0.1/rear.jpg")
        val retained = snapshot.copy(cameraUrl = "http://127.0.0.1/snapshot.jpg", cameraRotation = 90, webcams = listOf(camera, secondary))
        assertEquals(listOf(camera.copy(snapshotUrl = retained.cameraUrl, rotation = 90), secondary), retained.cameraViews())
        assertEquals(retained.cameraUrl, retained.copy(webcams = emptyList()).cameraViews().single().snapshotUrl)
    }

    @Test fun jobIdentitySurvivesPauseAndProgressButStopsOnTerminalOrOfflineState() {
        val key = snapshot.timelapseJobKey()
        assertNotNull(key)
        assertEquals(key, snapshot.copy(state = PrinterState.PAUSED, job = PrintJob("cube.gcode", progress = .5f)).timelapseJobKey())
        assertNotEquals(key, snapshot.copy(job = PrintJob("other.gcode")).timelapseJobKey())
        for (state in listOf(PrinterState.FINISHED, PrinterState.FAILED, PrinterState.IDLE, PrinterState.PREPARING)) {
            assertNull(snapshot.copy(state = state).timelapseJobKey())
        }
        assertNull(snapshot.copy(connection = ConnectionStatus.OFFLINE).timelapseJobKey())
    }
}
