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

class MoonrakerSpoolmanTest {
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
    fun mapsConnectedStatusAndSpools() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"result":{"spoolman_connected":true,"spoolman_url":"http://spoolman:7912"}}"""),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"result":[{"id":3,"filament":{"name":"PLA Blue","material":"PLA","color_hex":"0000FF"},"remaining_weight":742.5,"location":"Shelf"}]}""",
            ),
        )
        val status = driver.spoolman(profile(), null)
        assertTrue(status.enabled)
        assertTrue(status.connected)
        assertEquals("http://spoolman:7912", status.url)
        assertEquals("PLA Blue", status.spools.single().name)
        assertEquals(742.5f, status.spools.single().remainingWeight!!, 0.01f)
    }

    @Test
    fun rendersTheKlipperConfiguration() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"status":{"configfile":{"config":{"printer":{"kinematics":"corexy"},"gcode_macro PRINT_START":{"gcode":"G28"}}}}}}""",
            ),
        )
        val config = driver.configuration(profile(), null)
        assertTrue(config!!.contains("[printer]"))
        assertTrue(config.contains("kinematics = corexy"))
        assertTrue(config.contains("[gcode_macro PRINT_START]"))
    }

    @Test
    fun reportsDisconnectedWithoutFetchingSpools() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"spoolman_connected":false}}"""))
        val status = driver.spoolman(profile(), null)
        assertTrue(status.enabled)
        assertEquals(false, status.connected)
        assertEquals(1, server.requestCount)
    }
}
