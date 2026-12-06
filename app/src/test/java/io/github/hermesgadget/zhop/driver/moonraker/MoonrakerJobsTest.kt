package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class MoonrakerJobsTest {
    private lateinit var server: MockWebServer
    private lateinit var driver: MoonrakerDriver

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        driver = MoonrakerDriver()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun profile() = PrinterProfile(
        id = "voron",
        name = "Voron",
        driver = DriverType.MOONRAKER,
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    @Test
    fun historyMapsJobs() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"jobs":[{"job_id":"000720","filename":"Cube.gcode","status":"completed","start_time":1796471306.2,"print_duration":470.0,"filament_used":859.6}]}}""",
            ),
        )
        val history = driver.history(profile(), null, 5)
        assertEquals("Cube.gcode", history.single().fileName)
        assertEquals("completed", history.single().status)
        assertEquals(470L, history.single().durationSeconds)
        assertEquals("limit=5", server.takeRequest().requestUrl!!.query)
    }

    @Test
    fun queueMapsQueuedJobs() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"queue_state":"paused","queued_jobs":[{"job_id":"a","filename":"A.gcode","status":"queued","position":1},{"job_id":"b","filename":"B.gcode","status":"queued","position":0}]}}""",
            ),
        )
        val queue = driver.queue(profile(), null)
        assertEquals(listOf("B.gcode", "A.gcode"), queue.map { it.fileName })
    }

    @Test
    fun reprintStartsTheHistoryFilename() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.reprintHistory(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.HistoryEntry("1", "Cube.gcode", "completed"),
        )
        val request = server.takeRequest()
        assertEquals("/printer/print/start?filename=Cube.gcode", request.path)
    }

    @Test
    fun startsAndPausesTheQueue() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.queueStart(profile(), null)
        driver.queuePause(profile(), null)
        assertEquals("/server/job_queue/start", server.takeRequest().path)
        assertEquals("/server/job_queue/pause", server.takeRequest().path)
    }

    @Test
    fun movesAQueueItemToItsNewPosition() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        val item = io.github.hermesgadget.zhop.core.model.QueueItem("job-a", "A.gcode", "queued", 0)
        driver.moveQueueItem(profile(), null, item, 2, listOf(item))
        val request = server.takeRequest()
        assertEquals("/server/job_queue/job-a/move?position=2", request.path)
    }
}
