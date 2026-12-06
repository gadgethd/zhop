package io.github.hermesgadget.zhop.driver.bambuddy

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

class BambuddySpoolmanTest {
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
    )

    @Test
    fun mapsConnectedSpoolmanInventory() = runTest {
        server.enqueue(MockResponse().setBody("""{"enabled":true,"connected":true,"url":"http://spoolman"}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"spools":[{"id":7,"filament":{"name":"PETG Black","material":"PETG","color_hex":"000000"},"remaining_weight":450.0,"location":"AMS 1"}]}""",
            ),
        )
        val status = driver.spoolman(profile(), null)
        assertTrue(status.enabled)
        assertTrue(status.connected)
        assertEquals("PETG Black", status.spools.single().name)
        assertEquals(450f, status.spools.single().remainingWeight!!, 0.01f)
    }

    @Test
    fun stopsWhenDisabled() = runTest {
        server.enqueue(MockResponse().setBody("""{"enabled":false,"connected":false,"url":null}"""))
        val status = driver.spoolman(profile(), null)
        assertEquals(false, status.enabled)
        assertEquals(1, server.requestCount)
    }
}
