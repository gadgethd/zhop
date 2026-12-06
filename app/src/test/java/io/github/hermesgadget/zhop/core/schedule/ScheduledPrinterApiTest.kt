package io.github.hermesgadget.zhop.core.schedule

import io.github.hermesgadget.zhop.core.maintenance.Usage
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintSchedule
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ScheduledPrinterApiTest {
    private val api = ScheduledPrinterApi()
    private val file = ScheduleFile("folder/test.gcode", "folder/test.gcode", "folder/test.gcode", "100.0:42")
    private val moonFiles = """{"result":[{"path":"folder/test.gcode","modified":100.0,"size":42}]}"""
    private val idle = """{"result":{"status":{"print_stats":{"state":"standby"},"webhooks":{"state":"ready"},"idle_timeout":{"state":"Idle"}}}}"""
    private val paused = """{"result":{"queue_state":"paused","queued_jobs":[]}}"""
    private val added = """{"result":{"queue_state":"paused","queued_jobs":[{"job_id":"ABC","filename":"folder/test.gcode"}]}}"""
    private val loading = """{"result":{"queue_state":"loading","queued_jobs":[{"job_id":"ABC","filename":"folder/test.gcode"}]}}"""

    @Test fun `Moonraker verifies file and single queue entry before start`() = runTest {
        MockWebServer().use { server ->
            server.respond(moonFiles, idle, paused, added, idle, added, loading)
            val p = server.profile(DriverType.MOONRAKER)
            assertNotNull(api.prepare(p, null, job(p, file))?.invoke())
            val requests = List(7) { server.takeRequest() }
            assertEquals(listOf("GET", "GET", "GET", "POST", "GET", "GET", "POST"), requests.map { it.method })
            assertEquals("/server/job_queue/job", requests[3].path)
            assertEquals("""{"filenames":["folder/test.gcode"]}""", requests[3].body.readUtf8())
            assertEquals("/server/job_queue/start", requests[6].path)
        }
    }

    @Test fun `Moonraker never starts the queue when head changes after enqueue`() = runTest {
        MockWebServer().use { server ->
            server.respond(moonFiles, idle, paused, added, idle, added.replace("ABC", "OTHER"))
            val p = server.profile(DriverType.MOONRAKER)
            val dispatch = requireNotNull(api.prepare(p, null, job(p, file)))
            try { dispatch(); fail("Expected rejection") } catch (_: IllegalStateException) { }
            assertEquals(6, server.requestCount)
        }
    }

    @Test fun `busy Moonraker does not make any queue write`() = runTest {
        MockWebServer().use { server ->
            server.respond(moonFiles, idle.replace("standby", "printing"))
            val p = server.profile(DriverType.MOONRAKER)
            assertNull(api.prepare(p, null, job(p, file)))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `Bambuddy starts the newly staged item only and does not bypass filament checks`() = runTest {
        MockWebServer().use { server ->
            server.respond(
                """{"id":7,"filename":"test.gcode.3mf","created_at":"rev","file_size":42}""",
                """{"connected":true,"state":"IDLE","awaiting_plate_clear":false}""",
                """{"id":9,"printer_id":4,"library_file_id":7,"manual_start":true,"status":"pending"}""",
                """{"id":9,"manual_start":false,"status":"pending"}""",
            )
            val p = server.profile(DriverType.BAMBUDDY)
            val f = ScheduleFile("7", "test.gcode.3mf", null, "rev:42")
            requireNotNull(api.prepare(p, null, job(p, f))).invoke()
            val requests = List(4) { server.takeRequest() }
            assertEquals("/api/v1/library/files/7", requests[0].path)
            assertEquals("/api/v1/printers/4/status", requests[1].path)
            assertEquals("/api/v1/queue/", requests[2].path)
            assertEquals("/api/v1/queue/9/start", requests[3].path)
            val body = Json.parseToJsonElement(requests[2].body.readUtf8()).jsonObject
            assertEquals(JsonPrimitive(true), body["manual_start"])
            assertEquals(JsonPrimitive(false), body["skip_filament_check"])
            assertEquals(JsonPrimitive(1), body["quantity"])
        }
    }

    @Test fun `post does not replay on retry-after zero`() = runTest {
        MockWebServer().use { server ->
            server.respond(moonFiles, idle, paused)
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            server.respond(added)
            val p = server.profile(DriverType.MOONRAKER)
            val dispatch = requireNotNull(api.prepare(p, null, job(p, file)))
            try { dispatch(); fail("Expected rejection") } catch (_: Exception) { }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun `direct Bambu is unsupported even if a schedule is persisted`() = runTest {
        MockWebServer().use { server ->
            val p = server.profile(DriverType.BAMBU_LAN)
            assertFalse(p.driver.supportsSchedule())
            assertTrue(api.files(p, null).isEmpty())
            assertNull(api.prepare(p, null, job(p, file)))
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun `maintenance includes only completed records and sums real print duration`() = runTest {
        MockWebServer().use { server ->
            server.respond("""{"result":{"jobs":[
              {"job_id":"3","status":"failed","print_duration":600},
              {"job_id":"2","status":"completed","print_duration":3600.5,"total_duration":4000},
              {"job_id":"1","status":"completed","print_duration":3660.5,"total_duration":4100}
            ]}}""")
            assertEquals(Usage(2, 7261), api.usage(server.profile(DriverType.MOONRAKER), null, 10_000))
            assertEquals("/server/history/list", server.takeRequest().requestUrl?.encodedPath)
        }
    }

    private fun MockWebServer.respond(vararg responses: String) = responses.forEach { enqueue(MockResponse().setBody(it)) }
    private fun MockWebServer.profile(driver: DriverType) = PrinterProfile(
        "test-printer", "Test printer", driver, url("/").toString(),
        driverOptions = buildJsonObject { if (driver == DriverType.BAMBUDDY) put("printerId", 4) },
    )
    private fun job(p: PrinterProfile, f: ScheduleFile) = ScheduledJob(
        PrintSchedule("job", p.id, f.id, 1_000, "UTC", 0, f.path), "token", p.scheduleTarget(), f, 2_000,
    )
}
