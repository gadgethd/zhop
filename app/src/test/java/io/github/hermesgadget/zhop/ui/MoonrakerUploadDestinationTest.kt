package io.github.hermesgadget.zhop.ui

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.driver.moonraker.MoonrakerClient
import io.github.hermesgadget.zhop.ui.printer.UploadDestination
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class MoonrakerUploadDestinationTest {
    @Test fun `nested upload uses the gcodes root with a folder relative multipart filename`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"result":{}}"""))
            val profile = PrinterProfile("test", "Test", DriverType.MOONRAKER, server.url("/").toString())
            val folder = PrinterFolder("a/b", "b", path = "a/b")
            val destination = UploadDestination.forFolder(profile.driver, folder) as UploadDestination.Library
            val fileName = checkNotNull(destination.uploadName("cube.gcode"))
            val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
            MoonrakerClient(http).upload(profile, null, fileName, byteArrayOf(1), destination.folder)

            val request = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            assertEquals("POST", request.method)
            assertEquals("/server/files/upload?root=gcodes", request.path)
            assertTrue(request.body.readUtf8().contains("name=\"file\"; filename=\"a/b/cube.gcode\""))
        }
    }
}
