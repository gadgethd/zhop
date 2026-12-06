package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BambuddyJobsTest {
    private lateinit var server: MockWebServer
    private lateinit var driver: BambuddyDriver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        driver = BambuddyDriver()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun profile() = PrinterProfile(
        id = "mini",
        name = "Multi-Mini",
        driver = DriverType.BAMBUDDY,
        baseUrl = server.url("/").toString().trimEnd('/'),
        driverOptions = kotlinx.serialization.json.Json.parseToJsonElement("""{"printerId":1}""").jsonObject,
    )

    @Test
    fun historyMapsPrintLog() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":139,"archive_id":123,"print_name":"bearing","status":"completed","started_at":"2026-12-05T13:38:20.7","duration_seconds":1254,"filament_used_grams":6.17}],"total":1}""",
            ),
        )
        val history = driver.history(profile(), null, 5)
        assertEquals("bearing", history.single().fileName)
        assertEquals(1254L, history.single().durationSeconds)
        assertEquals(6.17f, history.single().filamentGrams!!, 0.001f)
        assertEquals("123", history.single().archiveId)
    }

    @Test
    fun reprintPostsToTheArchive() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        driver.reprintHistory(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.HistoryEntry("1", "bearing", "completed", archiveId = "123"),
        )
        assertEquals("/api/v1/archives/123/reprint", server.takeRequest().path)
    }

    @Test
    fun startsQueueByResumingThePrinterQueue() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        driver.queueStart(profile(), null)
        assertEquals("/api/v1/queue/printer/1/resume", server.takeRequest().path)
    }

    @Test
    fun reordersTheWholeQueue() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val first = io.github.hermesgadget.zhop.core.model.QueueItem("10", "A.3mf", "queued", 0)
        val second = io.github.hermesgadget.zhop.core.model.QueueItem("11", "B.3mf", "queued", 1)
        driver.moveQueueItem(profile(), null, second, 0, listOf(first, second))
        val request = server.takeRequest()
        assertEquals("/api/v1/queue/reorder", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"id\":11,\"position\":0"))
        assertTrue(body.contains("\"id\":10,\"position\":1"))
    }

    @Test
    fun queueMapsActiveArchiveNamesAndSkipsFinished() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":2,"archive_name":"Watch Box","status":"queued","position":1},{"id":1,"archive_name":"Cube","status":"queued","position":0},{"id":3,"archive_name":"Old","status":"completed","position":2}]""",
            ),
        )
        val queue = driver.queue(profile(), null)
        assertEquals(listOf("Cube", "Watch Box"), queue.map { it.fileName })
    }
}
