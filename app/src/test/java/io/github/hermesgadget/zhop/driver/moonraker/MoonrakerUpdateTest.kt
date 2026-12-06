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

class MoonrakerUpdateTest {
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
    fun mapsVersionInfoIntoUpdates() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"version_info":{"moonraker":{"version":"v1","remote_version":"v2"},"klipper":{"version":"v3","remote_version":"v3"},"system":{"version":null,"remote_version":null}}}}""",
            ),
        )
        val updates = driver.updates(profile(), null)
        assertEquals(listOf("klipper", "moonraker"), updates.map { it.component })
        assertTrue(updates.first { it.component == "moonraker" }.updateAvailable)
        assertEquals(false, updates.first { it.component == "klipper" }.updateAvailable)
    }
}
