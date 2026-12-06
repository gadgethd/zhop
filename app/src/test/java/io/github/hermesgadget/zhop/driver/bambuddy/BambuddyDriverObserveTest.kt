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
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    fun overlappingPrinterIdsUseTheirOwnServersStreamToken() = runTest {
        MockWebServer().use { other ->
            other.start()
            server.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
            server.enqueue(MockResponse().setBody("""{"token":"first-camera"}"""))
            other.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
            other.enqueue(MockResponse().setBody("""{"token":"second-camera"}"""))

            val firstProfile = profile()
            // Same app profile and server-local printer number, as after an endpoint edit.
            val secondProfile = firstProfile.copy(baseUrl = other.url("/").toString().trimEnd('/'))
            val first = driver.observe(firstProfile, null).take(2).toList().last()
            val second = driver.observe(secondProfile, null).take(2).toList().last()

            assertEquals(server.url("/api/v1/printers/2/camera/stream?fps=4&token=first-camera").toString(), first.cameraStreamUrl)
            assertEquals(other.url("/api/v1/printers/2/camera/stream?fps=4&token=second-camera").toString(), second.cameraStreamUrl)
            server.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
            // The unchanged endpoint reuses its own token even after another server has been observed.
            val firstAgain = driver.observe(firstProfile, null).take(2).toList().last()
            assertEquals(first.cameraStreamUrl, firstAgain.cameraStreamUrl)
            assertEquals(3, server.requestCount)
            assertEquals(2, other.requestCount)
        }
    }

    @Test
    fun credentialChangeDoesNotReuseThePreviousStreamToken() = runTest {
        repeat(2) { index ->
            server.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
            server.enqueue(MockResponse().setBody("""{"token":"camera-$index"}"""))
        }
        val profile = profile()
        val first = driver.observe(profile, "old-key").take(2).toList().last()
        val second = driver.observe(profile, "new-key").take(2).toList().last()

        assertEquals("camera-0", first.cameraStreamUrl?.substringAfter("token="))
        assertEquals("camera-1", second.cameraStreamUrl?.substringAfter("token="))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun tokenFailureIsRetriedInsteadOfCachingTheFallback() = runTest {
        server.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody("""{"connected":true,"state":"IDLE"}"""))
        server.enqueue(MockResponse().setBody("""{"token":"camera+/=&"}"""))

        val profile = profile()
        val fallback = driver.observe(profile, null).take(2).toList().last()
        val recovered = driver.observe(profile, null).take(2).toList().last()

        assertEquals(ConnectionStatus.ONLINE, fallback.connection)
        assertEquals(server.url("/api/v1/printers/2/camera/stream?fps=4").toString(), fallback.cameraStreamUrl)
        assertEquals("camera+/=&", recovered.cameraStreamUrl?.toHttpUrl()?.queryParameter("token"))
        assertEquals(4, server.requestCount)
    }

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
