package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BambuddyFolderTest {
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
    fun listsOnlyFoldersAtTheRequestedLevel() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":1,"name":"MakerWorld","parent_id":null},{"id":2,"name":"Nested","parent_id":1}]""",
            ),
        )
        val root = driver.folders(profile(), null, null)
        assertEquals(listOf("MakerWorld"), root.map { it.name })
        assertEquals("1", root.single().id)
    }

    @Test
    fun listsFilesForAFolder() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":43,"filename":"cube.gcode.3mf","file_size":"123","print_name":"Cube"}]""",
            ),
        )
        val files = driver.listFiles(profile(), null, PrinterFolder("1", "MakerWorld"))
        assertEquals("Cube", files.single().name)
        val request = server.takeRequest().requestUrl!!
        assertEquals("1", request.queryParameter("folder_id"))
        assertEquals("false", request.queryParameter("include_root"))
        assertTrue(request.encodedPath == "/api/v1/library/files/")
    }

    @Test
    fun createsAFolderWithTheParentId() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":2,"name":"Nested","parent_id":1}"""))
        driver.createFolder(profile(), null, PrinterFolder("1", "MakerWorld"), "Nested")
        val request = server.takeRequest()
        assertEquals("/api/v1/library/folders/", request.path)
        assertTrue(request.body.readUtf8().contains("\"parent_id\":1"))
    }

    @Test
    fun movesAFileToAFolder() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        driver.moveFile(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.PrintFile("43", "Cube.3mf"),
            PrinterFolder("1", "MakerWorld"),
        )
        val request = server.takeRequest()
        assertEquals("/api/v1/library/files/move", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"file_ids\":[43]"))
        assertTrue(body.contains("\"folder_id\":1"))
    }

    @Test
    fun renamesALibraryFile() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":43,"filename":"New.3mf"}"""))
        driver.renameFile(
            profile(),
            null,
            io.github.hermesgadget.zhop.core.model.PrintFile("43", "Cube.3mf"),
            "New.3mf",
        )
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/library/files/43", request.path)
        assertTrue(request.body.readUtf8().contains("\"filename\":\"New.3mf\""))
    }
}
