package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BambuddyDriverCommandTest {
    private lateinit var server: MockWebServer
    private lateinit var driver: BambuddyDriver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        driver = BambuddyDriver()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun profile() = PrinterProfile(
        id = "multi-mini",
        name = "Multi-Mini",
        driver = DriverType.BAMBUDDY,
        baseUrl = server.url("/").toString().trimEnd('/'),
        driverOptions = buildJsonObject { put("printerId", 1) },
    )

    private fun enqueue(body: String = """{"success":true}""") {
        server.enqueue(MockResponse().setBody(body))
    }

    @Test
    fun pauseUsesPrinterScopedEndpoint() = runTest {
        enqueue()
        assertTrue(driver.execute(profile(), null, PrinterCommand.Pause) is CommandResult.Success)
        assertEquals("/api/v1/printers/1/print/pause", server.takeRequest().path)
    }

    @Test
    fun lightUsesBooleanQuery() = runTest {
        enqueue()
        driver.execute(profile(), null, PrinterCommand.SetLight(true))
        assertEquals("/api/v1/printers/1/chamber-light?on=true", server.takeRequest().path)
    }

    @Test
    fun nozzleTargetIncludesNozzleIndex() = runTest {
        enqueue()
        driver.execute(profile(), null, PrinterCommand.SetNozzleTarget(210))
        assertEquals("/api/v1/printers/1/temperature/nozzle?target=210&nozzle=0", server.takeRequest().path)
    }

    @Test
    fun fanUsesPrinterScopedEndpoint() = runTest {
        enqueue()
        driver.execute(profile(), null, PrinterCommand.SetFanPercent(80))
        assertEquals("/api/v1/printers/1/fan-speed?fan=part&speed=80", server.takeRequest().path)
    }

    @Test
    fun startFileCreatesThenStartsQueueItem() = runTest {
        enqueue("""{"id":7}""")
        enqueue("""{"success":true}""")
        val file = PrintFile(id = "43", name = "battery_caddy.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file))
        assertTrue(result is CommandResult.Success)
        val create = server.takeRequest()
        val start = server.takeRequest()
        assertEquals("/api/v1/queue/", create.path)
        assertEquals("/api/v1/queue/7/start?skip_filament_check=true", start.path)
        assertTrue(create.body.readUtf8().contains("\"library_file_id\":43"))
    }
}
