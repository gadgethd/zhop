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

class MoonrakerPowerTest {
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
    fun listsPowerDevices() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"devices":[{"device":"homeassistant_switch","status":"on","locked_while_printing":true,"type":"homeassistant"}]}}""",
            ),
        )
        val devices = driver.powerDevices(profile(), null)
        assertEquals("homeassistant_switch", devices.single().id)
        assertTrue(devices.single().on)
        assertTrue(devices.single().lockedWhilePrinting)
    }

    @Test
    fun postsPowerActionAsJson() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.setPower(profile(), null, "homeassistant_switch", false)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/machine/device_power/device", request.path)
        assertTrue(request.body.readUtf8().contains("\"action\":\"off\""))
    }
}
