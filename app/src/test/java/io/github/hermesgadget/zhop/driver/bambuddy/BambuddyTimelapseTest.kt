package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class BambuddyTimelapseTest {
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
        id = "bambu",
        name = "Multi-Mini",
        driver = DriverType.BAMBUDDY,
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    @Test
    fun listsOnlyArchivesThatHaveATimelapse() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":83,"print_name":"Quest stand","timelapse_path":"archive/83/layer_timelapse.mp4"},{"id":82,"print_name":"No video","timelapse_path":null}]""",
            ),
        )
        val items = driver.timelapses(profile(), null)
        assertEquals(1, items.size)
        assertEquals("83", items.single().id)
        assertEquals("Quest stand.mp4", items.single().name)
        val request = server.takeRequest()
        assertEquals("/api/v1/archives/", request.requestUrl!!.encodedPath)
        assertEquals("100", request.requestUrl!!.queryParameter("limit"))
    }
}
