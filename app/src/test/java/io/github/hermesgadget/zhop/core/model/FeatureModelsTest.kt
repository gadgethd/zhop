package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class FeatureModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun missingPrintMetadataStaysUnknown() {
        assertEquals(PrintMetadata(), json.decodeFromString<PrintMetadata>("{}"))
        assertNull(PrintMetadata().materials)
        assertNull(PrintMetadata().nozzleDiameterMm)
        assertNull(PrintMetadata().nozzleTemperaturesC)
        assertNull(PrintMetadata().bedTemperatureC)
        assertNull(PrintMetadata().filamentGrams)
        assertNull(PrintMetadata().layerCount)
        assertEquals(PrintReadiness.UNKNOWN, json.decodeFromString<PrintReadinessResult>("{}").status)
    }

    @Test fun readinessRetainsRequirementsAndReasons() {
        val result = PrintReadinessResult(
            status = PrintReadiness.WARNING,
            metadata = PrintMetadata(setOf("PLA", "PETG"), 0.4, setOf(210, 240), 65, 12.5, 120),
            reasons = listOf("Filament availability could not be verified."),
        )
        assertEquals(result, roundTrip(result))
    }

    @Test fun unknownHmsCodeRetainsRawCodeAndModuleWithoutInventingAnEntry() {
        val result = json.decodeFromString<HmsExplanation>("""{"rawCode":"ABCD-1234","module":"AMS"}""")
        assertEquals("ABCD-1234", result.rawCode)
        assertEquals("AMS", result.module)
        assertNull(result.entry)
    }

    @Test fun catalogEntrySupportsMissingSeverityAndDocumentation() {
        val entry = json.decodeFromString<HmsCatalogEntry>(
            """{"title":"Filament not detected","likelyCause":"Spool is empty","suggestedAction":"Check the spool"}""",
        )
        assertNull(entry.severity)
        assertNull(entry.documentationUrl)
        val explained = HmsExplanation("ABCD-1234", entry = entry.copy(severity = PrinterMessage.Severity.WARNING))
        assertEquals(explained, roundTrip(explained))
    }

    @Test fun scheduleKeepsUnconfirmedStateDistinctFromStarted() {
        val pending = PrintSchedule(
            id = "schedule-1",
            printerId = "p1",
            fileId = "sample.gcode",
            filePath = "test/sample.gcode",
            requestedAtEpochMillis = 1_800_000_000_000,
            requestedZoneId = "Europe/London",
            createdAtEpochMillis = 1_799_999_000_000,
        )
        assertEquals(PrintScheduleState.SCHEDULED, pending.state)
        assertEquals(PrintScheduleRecurrence.ONCE, pending.recurrence)
        assertEquals(pending, roundTrip(pending))

        val unconfirmed = pending.copy(
            state = PrintScheduleState.UNCONFIRMED,
            lastAttemptAtEpochMillis = pending.requestedAtEpochMillis,
            lastError = "Start was not confirmed",
            updatedAtEpochMillis = pending.requestedAtEpochMillis,
        )
        assertEquals(unconfirmed, roundTrip(unconfirmed))
    }

    @Test fun localWindowSupportsMidnightAndRejectsAmbiguousOrOutOfRangeEndpoints() {
        val overnight = LocalTimeWindow(22 * 60, 6 * 60)
        assertEquals(overnight, roundTrip(overnight))
        assertThrows(IllegalArgumentException::class.java) { LocalTimeWindow(-1, 0) }
        assertThrows(IllegalArgumentException::class.java) { LocalTimeWindow(0, 1440) }
        assertThrows(IllegalArgumentException::class.java) { LocalTimeWindow(60, 60) }
    }

    @Test fun maintenanceDueStateAndServiceHistoryRoundTrip() {
        val record = MaintenanceRecord(
            printerId = "p1",
            itemId = "rails",
            completedPrints = 32,
            printSeconds = 20_000,
            intervalPrints = 30,
            intervalPrintSeconds = 18_000,
            dueState = MaintenanceDueState.DUE,
            serviceHistory = listOf(MaintenanceServiceEvent(1_799_000_000_000, 2, 2_100)),
        )
        assertEquals(record, roundTrip(record))
    }

    @Test fun notificationOverrideDistinguishesInheritFromExplicitFalse() {
        val decoded = json.decodeFromString<PrinterNotificationOverrides>(
            """{"notifyErrors":false,"notifyStatusMessages":true,"futureSetting":true}""",
        )
        assertEquals(false, decoded.notifyErrors)
        assertEquals(true, decoded.notifyStatusMessages)
        assertNull(decoded.notifyPrintStarted)
        assertFalse(decoded.muted)
        assertEquals(decoded, roundTrip(decoded))
    }

    @Test fun timelapseDefaultsAreOptInAndBounded() {
        val defaults = json.decodeFromString<TimelapsePreferences>("{}")
        assertFalse(defaults.enabled)
        assertEquals(10, defaults.sampleIntervalSeconds)
        assertEquals(1_073_741_824L, defaults.maxStorageBytes)
        assertEquals(10, defaults.retentionCount)
        assertThrows(IllegalArgumentException::class.java) { defaults.copy(sampleIntervalSeconds = 0) }
        assertThrows(IllegalArgumentException::class.java) { defaults.copy(maxStorageBytes = 0) }
        assertThrows(IllegalArgumentException::class.java) { defaults.copy(retentionCount = 0) }
    }

    @Test fun backupIntervalAndRetentionMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { AutomaticBackupSettings(intervalDays = 0) }
        assertThrows(IllegalArgumentException::class.java) { AutomaticBackupSettings(retentionCount = 0) }
    }

    @Test fun legacyBackupStillDecodesWithoutNewSettingsOrCredentials() {
        val backup = ZhopJson.decodeFromString<FleetBackup>(
            """{
                "app":"LayerFleet", "version":1,
                "printers":[{"profile":{"id":"p1","name":"Test printer","driver":"MOONRAKER","baseUrl":"http://192.0.2.1"}}],
                "groups":[{"id":"group-1","name":"Test group","printerIds":["p1"]}],
                "settings":{"themeMode":"dark","notifyErrors":false}
            }""",
        )
        assertEquals("LayerFleet", backup.app)
        assertEquals(1, backup.version)
        assertEquals("p1", backup.printers.single().profile.id)
        assertNull(backup.printers.single().apiKey)
        assertEquals(setOf("p1"), backup.groups.single().printerIds)
        assertEquals(BackupSettings(themeMode = "dark", notifyErrors = false), backup.settings)
        assertEquals(backup, ZhopJson.decodeFromString<FleetBackup>(ZhopJson.encodeToString(backup)))
    }

    private inline fun <reified T> roundTrip(value: T): T = json.decodeFromString(json.encodeToString(value))
}
