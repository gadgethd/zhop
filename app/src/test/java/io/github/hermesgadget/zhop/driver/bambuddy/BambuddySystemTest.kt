package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BambuddySystemTest {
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
        driverOptions = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"printerId":1}""",
        ).jsonObject,
    )

    @Test
    fun mapsMaintenanceItems() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"printer_id":1,"printer_name":"Multi-Mini","maintenance_items":[{"id":4,"maintenance_type_name":"Lubricate rails","enabled":true,"interval_hours":50,"hours_since_maintenance":60,"is_due":true,"is_warning":false}]}]""",
            ),
        )
        val maintenance = driver.maintenance(profile(), null)
        assertEquals("Lubricate rails", maintenance.single().name)
        assertTrue(maintenance.single().due)
    }

    @Test
    fun mapsFirmwareUpdateForThisPrinter() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"updates":[{"printer_id":1,"current_version":"1.0","latest_version":"1.1","update_available":true},{"printer_id":2,"current_version":"2.0","latest_version":"2.0","update_available":false}]}""",
            ),
        )
        val updates = driver.updates(profile(), null)
        assertEquals(1, updates.size)
        assertEquals("Firmware", updates.single().component)
        assertTrue(updates.single().updateAvailable)
    }

    @Test
    fun performsMaintenanceOnAnItem() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        driver.performMaintenance(profile(), null, "4")
        assertEquals("/api/v1/maintenance/items/4/perform", server.takeRequest().path)
    }
}
