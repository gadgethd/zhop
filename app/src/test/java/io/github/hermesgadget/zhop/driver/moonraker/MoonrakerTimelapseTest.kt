package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MoonrakerTimelapseTest {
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
    fun listsVideoAndImageTimelapsesAndSkipsOtherFiles() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":[{"path":"cube.mp4","modified":10.0,"size":1000},{"path":"cube.jpg","modified":9.0,"size":200},{"path":"notes.txt","modified":8.0,"size":10}]}""",
            ),
        )
        val items = driver.timelapses(profile(), null)
        assertEquals(2, items.size)
        assertEquals("cube.mp4", items[0].name)
        assertEquals("video/mp4", items[0].mimeType)
        assertEquals("image/jpeg", items[1].mimeType)
        assertTrue(items.none { it.name.endsWith(".txt") })
        val request = server.takeRequest()
        assertEquals("/server/files/list", request.requestUrl!!.encodedPath)
        assertEquals("timelapse", request.requestUrl!!.queryParameter("root"))
    }
}
