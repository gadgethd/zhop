package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class BambuddyDriverObserveTest {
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
        id = "regular-mini",
        name = "Regular-Mini",
        driver = DriverType.BAMBUDDY,
        baseUrl = server.url("/").toString().trimEnd('/'),
        driverOptions = buildJsonObject { put("printerId", 2) },
    )

    @Test
    fun cameraFailureDoesNotTurnAHealthyPrinterOffline() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"connected":true,"state":"RUNNING","current_print":"part.gcode","progress":42}""",
            ),
        )
        // The stream-token endpoint is allowed to fail; the status endpoint is
        // the source of truth for the printer.
        server.enqueue(MockResponse().setResponseCode(503))

        val snapshots = driver.observe(profile(), null).take(2).toList()

        assertEquals(ConnectionStatus.CONNECTING, snapshots.first().connection)
        assertEquals(ConnectionStatus.ONLINE, snapshots.last().connection)
        assertEquals(PrinterState.PRINTING, snapshots.last().state)
        assertEquals("part.gcode", snapshots.last().job?.filename)
    }
}
