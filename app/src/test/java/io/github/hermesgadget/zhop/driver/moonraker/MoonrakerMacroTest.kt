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

class MoonrakerMacroTest {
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
    fun readsMacroDescriptionAndParametersFromConfig() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"status":{"configfile":{"config":{
                  "gcode_macro TEST_SPEED": {
                    "description": "Run a speed test",
                    "gcode": "SET_VELOCITY_LIMIT ACCEL={params.SPEED|default(100)}"
                  },
                  "gcode_macro CLEAN": {"gcode": "G28"}
                }}}}}""",
            ),
        )
        val macros = driver.macros(profile(), null)
        assertEquals(listOf("CLEAN", "TEST_SPEED"), macros.map { it.name })
        val test = macros.first { it.name == "TEST_SPEED" }
        assertEquals("Run a speed test", test.description)
        assertEquals("SPEED", test.parameters.single().name)
        assertEquals("100", test.parameters.single().defaultValue)
        assertTrue(server.takeRequest().path!!.startsWith("/printer/objects/query"))
    }

    @Test
    fun macroParametersAreAppendedToTheScript() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.execute(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.PrinterCommand.RunMacro(
                "TEST_SPEED",
                mapOf("SPEED" to "150"),
            ),
        )
        assertEquals(
            "/printer/gcode/script?script=TEST_SPEED%20SPEED%3D150",
            server.takeRequest().path,
        )
    }
}
