package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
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

class BambuddyDriverPreviewTest {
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

    @Test
    fun plateThumbnailsAreReturnedAsPreviews() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"file_id":43,"plates":[{"index":1,"name":"battery_caddy.stl","has_thumbnail":true,"thumbnail_url":null}]}"""
            )
        )
        val previews = driver.filePreviews(profile(), null, PrintFile(id = "43", name = "battery_caddy.gcode.3mf"))
        assertEquals(1, previews.size)
        assertEquals("battery_caddy.stl", previews.single().label)
        assertTrue(previews.single().url.endsWith("/api/v1/library/files/43/plate-thumbnail/1"))
        assertEquals("/api/v1/library/files/43/plates", server.takeRequest().path)
    }
}
