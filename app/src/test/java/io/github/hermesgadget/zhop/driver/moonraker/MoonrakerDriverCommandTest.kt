package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MoonrakerDriverCommandTest {
    private lateinit var server: MockWebServer
    private lateinit var driver: MoonrakerDriver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        driver = MoonrakerDriver()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun profile() = PrinterProfile(
        id = "voron",
        name = "Voron",
        driver = DriverType.MOONRAKER,
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    private fun enqueueOk() {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
    }

    @Test
    fun pausePostsTheRightEndpoint() = runTest {
        enqueueOk()
        assertTrue(driver.execute(profile(), null, PrinterCommand.Pause) is io.github.hermesgadget.zhop.core.model.CommandResult.Success)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/printer/print/pause", request.path)
    }

    @Test
    fun nozzleTargetIsEncodedAsGcode() = runTest {
        enqueueOk()
        driver.execute(profile(), null, PrinterCommand.SetNozzleTarget(210))
        assertEquals("/printer/gcode/script?script=M104%20S210", server.takeRequest().path)
    }

    @Test
    fun startFileUsesFilenameQuery() = runTest {
        enqueueOk()
        val file = PrintFile(id = "cube.gcode", name = "cube.gcode", path = "cube.gcode")
        driver.execute(profile(), null, PrinterCommand.StartFile(file))
        assertEquals("/printer/print/start?filename=cube.gcode", server.takeRequest().path)
    }

    @Test
    fun emergencyStopPosts() = runTest {
        enqueueOk()
        driver.execute(profile(), null, PrinterCommand.EmergencyStop)
        assertEquals("/printer/emergency_stop", server.takeRequest().path)
    }

    @Test
    fun motorsOffSendsM84() = runTest {
        enqueueOk()
        driver.execute(profile(), null, PrinterCommand.MotorsOff)
        assertEquals("/printer/gcode/script?script=M84", server.takeRequest().path)
    }
}
