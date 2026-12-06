package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class BambuddyClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: BambuddyClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = BambuddyClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun profile() = PrinterProfile(
        id = "bambu",
        name = "Bambu",
        driver = DriverType.BAMBUDDY,
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    @Test
    fun listPrintersUsesTrailingSlash() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        client.get(profile(), null, "/api/v1/printers/")
        assertEquals("/api/v1/printers/", server.takeRequest().path)
    }

    @Test
    fun postQueueSendsJsonBody() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":7}"""))
        client.post(
            profile(),
            null,
            "/api/v1/queue/",
            body = buildJsonObject {
                put("printer_id", 1)
                put("library_file_id", 43)
            },
        )
        val request = server.takeRequest()
        assertEquals("/api/v1/queue/", request.path)
        assertEquals("""{"printer_id":1,"library_file_id":43}""", request.body.readUtf8())
    }

    @Test
    fun apiKeyHeaderIsSent() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        client.get(profile(), "key-123", "/api/v1/printers/")
        assertEquals("key-123", server.takeRequest().getHeader("X-API-Key"))
    }
}
