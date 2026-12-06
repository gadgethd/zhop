package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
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
        val create = server.takeRequest()
        val start = server.takeRequest()
        assertEquals("/api/v1/queue/", create.path)
        assertEquals("/api/v1/queue/7/start", start.path)
        val body = Json.parseToJsonElement(create.body.readUtf8()).jsonObject
        assertEquals("43", body["library_file_id"].toString())
        assertTrue("Filament checks must be enabled by default", "skip_filament_check" !in body)
        assertEquals(CommandResult.Success("Bambuddy accepted the start request for queue item #7"), result)
    }

    @Test
    fun creationWithoutAQueueIdNeverSendsStart() = runTest {
        enqueue("""{"success":true}""")
        enqueue() // Prevent a hang if a regression sends an unexpected start.
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertEquals(FailureKind.BAD_RESPONSE, result.kind)
        assertTrue(result.message, result.message.contains("Check the Bambuddy queue before trying again"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun unreadableStartReplyPreservesTheCreatedItemAsUnconfirmed() = runTest {
        enqueue("""{"id":7}""")
        enqueue("not JSON")
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertEquals(FailureKind.BAD_RESPONSE, result.kind)
        assertTrue(result.message, result.message.contains("Queue item #7"))
        assertTrue(result.message, result.message.contains("could not confirm the start"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun rejectedStartPreservesTheQueueItemAndDoesNotRetry() = runTest {
        enqueue("""{"id":7}""")
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"detail":"Not enough filament"}"""))
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertTrue(result.message, result.message.contains("queue item #7", ignoreCase = true))
        assertTrue(result.message, result.message.contains("Not enough filament"))
        assertTrue(result.message, result.message.contains("before trying again"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun explicitNegativeStartAcknowledgementIsNotSuccess() = runTest {
        enqueue("""{"id":7}""")
        enqueue("""{"success":false}""")
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertEquals(FailureKind.PRINTER_REJECTED, result.kind)
        assertTrue(result.message, result.message.contains("queue item #7", ignoreCase = true))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun startDoesNotFollowRetryAfterZero() = runTest {
        enqueue("""{"id":7}""")
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        enqueue() // A replay would get a successful response.
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertTrue(result.message, result.message.contains("queue item #7", ignoreCase = true))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun createDoesNotFollowRetryAfterZero() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        enqueue("""{"id":7}""")
        enqueue()
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertTrue(result.message, result.message.contains("queue creation", ignoreCase = true))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun disconnectedStartReportsUnknownOutcomeAndKeepsTheQueueItem() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":7}""").setHeader("Connection", "close"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        val file = PrintFile(id = "43", name = "part.gcode.3mf")
        val result = driver.execute(profile(), null, PrinterCommand.StartFile(file)) as CommandResult.Failure

        assertEquals(FailureKind.UNREACHABLE, result.kind)
        assertTrue(result.message, result.message.contains("queue item #7", ignoreCase = true))
        assertTrue(result.message, result.message.contains("could not confirm", ignoreCase = true))
        assertEquals(2, server.requestCount)
    }
}
