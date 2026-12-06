package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MoonrakerBedMeshTest {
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
    fun mapsTheLiveBedMesh() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"status":{"bed_mesh":{"profile_name":"default","mesh_min":[10.0,10.0],"mesh_max":[220.0,220.0],"probed_matrix":[[0.1,0.2],[0.3,0.4]],"mesh_matrix":[[0.11,0.21],[0.31,0.41]],"profiles":{"default":{},"cold":{}}}}}}""",
            ),
        )
        val mesh = driver.bedMesh(profile(), null)!!
        assertEquals("default", mesh.profileName)
        assertEquals(listOf(10f, 10f), mesh.meshMin)
        assertEquals(listOf(220f, 220f), mesh.meshMax)
        assertEquals(2, mesh.matrix.size)
        assertEquals(0.31f, mesh.matrix[1][0], 0.001f)
        assertEquals(listOf("cold", "default"), mesh.profiles)
        assertFalse(mesh.isEmpty)
        val request = server.takeRequest()
        assertEquals("/printer/objects/query", request.requestUrl!!.encodedPath)
        assertEquals(
            "profile_name,mesh_min,mesh_max,probed_matrix,mesh_matrix,profiles",
            request.requestUrl!!.queryParameter("bed_mesh"),
        )
    }

    @Test
    fun reportsAnEmptyMeshWithoutFailing() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"status":{"bed_mesh":{"profile_name":null,"mesh_min":null,"mesh_max":null,"probed_matrix":null,"mesh_matrix":null,"profiles":null}}}}""",
            ),
        )
        val mesh = driver.bedMesh(profile(), null)!!
        assertTrue(mesh.isEmpty)
        assertTrue(mesh.matrix.isEmpty())
    }
}
