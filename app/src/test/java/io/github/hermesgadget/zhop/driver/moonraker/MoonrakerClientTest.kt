package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MoonrakerClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: MoonrakerClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = MoonrakerClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun profile() = PrinterProfile(
        id = "test",
        name = "Test",
        driver = DriverType.MOONRAKER,
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    @Test
    fun getSendsQueryAndApiKey() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"status":{"print_stats":{"state":"printing"}}}}"""))
        val response = client.get(
            profile(),
            "secret",
            "/printer/objects/query",
            mapOf("print_stats" to null),
        )
        val request = server.takeRequest()
        assertEquals("/printer/objects/query?print_stats", request.path)
        assertEquals("secret", request.getHeader("X-Api-Key"))
        assertEquals("printing", client.objectStatus(response)?.get("print_stats")?.jsonObject?.get("state")?.toString()?.trim('"'))
    }

    @Test
    fun postEncodesScript() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        client.post(profile(), null, "/printer/gcode/script", mapOf("script" to "M104 S210"))
        val request = server.takeRequest()
        assertEquals("/printer/gcode/script?script=M104%20S210", request.path)
    }

    @Test
    fun webcamUrlsResolveAgainstTheWebUiOrigin() {
        val profile = PrinterProfile(
            id = "voron",
            name = "Voron",
            driver = DriverType.MOONRAKER,
            baseUrl = "http://192.0.2.10:7125",
        )
        assertEquals(
            "http://192.0.2.10/webcam/?action=stream",
            client.resolveWebcam(profile, "/webcam/?action=stream"),
        )
    }

    @Test
    fun fileDeleteAndUploadUseTheFileApi() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        client.delete(profile(), null, "/server/files/gcodes/cube.gcode")
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/server/files/gcodes/cube.gcode", delete.path)

        server.enqueue(MockResponse().setBody("""{"result":{"item":{"path":"cube.gcode"}}}"""))
        client.upload(profile(), null, "cube.gcode", "G28".toByteArray())
        val upload = server.takeRequest()
        assertEquals("POST", upload.method)
        assertTrue(upload.path!!.startsWith("/server/files/upload?root=gcodes"))
        assertTrue(upload.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
    }

    @Test
    fun fileDownloadReturnsBytes() = runTest {
        server.enqueue(MockResponse().setBody("G28\n"))
        val bytes = client.download(profile(), null, "/server/files/gcodes/cube.gcode")
        assertEquals("G28\n", bytes?.toString(Charsets.UTF_8))
        assertEquals("/server/files/gcodes/cube.gcode", server.takeRequest().path)
    }

    @Test
    fun httpErrorBecomesDriverException() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"Klipper not ready"}}"""))
        val error = runCatching { client.get(profile(), null, "/printer/info") }.exceptionOrNull()
        assertEquals("Klipper not ready", error?.message)
    }
}
