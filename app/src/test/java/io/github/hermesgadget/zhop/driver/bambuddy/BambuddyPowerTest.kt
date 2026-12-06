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

class BambuddyPowerTest {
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
    fun listsSmartPlugs() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":1,"name":"Printer plug","plug_type":"homeassistant","state":"on"}]""",
            ),
        )
        val devices = driver.powerDevices(profile(), null)
        assertEquals("Printer plug", devices.single().label)
        assertTrue(devices.single().on)
    }

    @Test
    fun postsSmartPlugAction() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        driver.setPower(profile(), null, "1", false)
        val request = server.takeRequest()
        assertEquals("/api/v1/smart-plugs/1/control", request.path)
        assertTrue(request.body.readUtf8().contains("\"action\":\"off\""))
    }
}
