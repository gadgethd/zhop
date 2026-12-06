package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class MoonrakerFolderTest {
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
    fun listsDirectoriesInsideGcodes() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"dirs":[{"dirname":"Moon"},{"dirname":".thumbs"}],"files":[]}}""",
            ),
        )
        val folders = driver.folders(profile(), null, null)
        assertEquals(listOf("Moon"), folders.map { it.name })
        assertEquals("Moon", folders.single().path)
        assertEquals("path=gcodes", server.takeRequest().requestUrl!!.query)
    }

    @Test
    fun listsFilesWithRelativePathsInsideAFolder() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"dirs":[],"files":[{"filename":"Cube.gcode","size":123,"modified":1700000000}]}}""",
            ),
        )
        val files = driver.listFiles(profile(), null, PrinterFolder("Moon", "Moon", path = "Moon"))
        assertEquals("Cube.gcode", files.single().name)
        assertEquals("Moon/Cube.gcode", files.single().path)
        assertEquals("path=gcodes/Moon", server.takeRequest().requestUrl!!.query)
    }

    @Test
    fun createsAFolderUnderTheCurrentPath() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.createFolder(profile(), null, PrinterFolder("Moon", "Moon", path = "Moon"), "New")
        val request = server.takeRequest()
        assertEquals("/server/files/mkdir?path=gcodes%2FMoon%2FNew", request.path)
    }

    @Test
    fun movesAFileIntoAFolder() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.moveFile(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.PrintFile("1", "Cube.gcode", path = "Cube.gcode"),
            PrinterFolder("Moon", "Moon", path = "Moon"),
        )
        val request = server.takeRequest()
        assertEquals("/server/files/move", request.requestUrl!!.encodedPath)
        assertEquals("gcodes/Cube.gcode", request.requestUrl!!.queryParameter("source"))
        assertEquals("gcodes/Moon/Cube.gcode", request.requestUrl!!.queryParameter("dest"))
    }

    @Test
    fun renamesAFileInPlace() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":"ok"}"""))
        driver.renameFile(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.PrintFile("1", "Cube.gcode", path = "Moon/Cube.gcode"),
            "New.gcode",
        )
        val request = server.takeRequest()
        assertEquals("/server/files/move", request.requestUrl!!.encodedPath)
        assertEquals("gcodes/Moon/Cube.gcode", request.requestUrl!!.queryParameter("source"))
        assertEquals("gcodes/Moon/New.gcode", request.requestUrl!!.queryParameter("dest"))
    }
}
