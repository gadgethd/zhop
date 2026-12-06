package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class MoonrakerDriverPreviewTest {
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

    @Test
    fun largestThumbnailIsResolvedAndUrlEncoded() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"thumbnails":[{"width":32,"height":32,"relative_path":".thumbs/small.png"},{"width":300,"height":300,"relative_path":".thumbs/foo bar-300x300.png"}]}}"""
            )
        )
        val previews = driver.filePreviews(
            profile(),
            null,
            PrintFile(id = "dir/foo bar.gcode", name = "foo bar.gcode", path = "dir/foo bar.gcode"),
        )
        assertEquals(1, previews.size)
        assertEquals(300, previews.single().width)
        assertEquals("http://" + server.hostName + ":" + server.port + "/server/files/gcodes/.thumbs/foo%20bar-300x300.png", previews.single().url)
        assertEquals("/server/files/metadata?filename=dir%2Ffoo%20bar.gcode", server.takeRequest().path)
    }
}
