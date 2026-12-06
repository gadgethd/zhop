package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FleetBackupTest {
    @Test
    fun backupRoundTripsPrintersGroupsAndSettings() {
        val backup = FleetBackup(
            exportedAt = "2026-12-05T00:00:00Z",
            printers = listOf(
                BackupPrinter(
                    profile = PrinterProfile(
                        id = "voron",
                        name = "Voron",
                        driver = DriverType.MOONRAKER,
                        baseUrl = "http://192.0.2.10:7125",
                        sortOrder = 0,
                        driverOptions = JsonObject(emptyMap()),
                    ),
                ),
            ),
            groups = listOf(PrinterGroup(id = "group-1", name = "Klipper", printerIds = setOf("voron"))),
            settings = BackupSettings(
                themeMode = "dark",
                amoled = true,
                notifyPrintStarted = false,
                notifyStatusMessages = true,
                notifyCameraImage = false,
                progressNotifyStep = 10,
            ),
        )
        val decoded = ZhopJson.decodeFromString<FleetBackup>(ZhopJson.encodeToString(backup))
        assertEquals("Zhop", decoded.app)
        assertEquals(1, decoded.printers.size)
        assertEquals("Voron", decoded.printers.single().profile.name)
        assertNull(decoded.printers.single().apiKey)
        assertEquals(setOf("voron"), decoded.groups.single().printerIds)
        assertEquals("dark", decoded.settings?.themeMode)
        assertEquals(true, decoded.settings?.amoled)
        assertEquals(false, decoded.settings?.notifyPrintStarted)
        assertEquals(true, decoded.settings?.notifyStatusMessages)
        assertEquals(false, decoded.settings?.notifyCameraImage)
        assertEquals(10, decoded.settings?.progressNotifyStep)
    }
}
