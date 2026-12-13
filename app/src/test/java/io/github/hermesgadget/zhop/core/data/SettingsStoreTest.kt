package io.github.hermesgadget.zhop.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hermesgadget.zhop.core.model.AutomaticBackupSettings
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.MacroPreferences
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun restoreMergesGroupsUnlessReplacementWasConfirmed() = runBlocking {
        withStore { data ->
            val store = SettingsStore(data)
            val local = PrinterGroup("g", "Local", setOf("a"))
            val other = PrinterGroup("other", "Other", setOf("c"))
            store.setGroups(listOf(local, other))
            store.restore(PendingRestore("1", emptyList(), null, false))
            assertEquals(listOf(local, other), store.settings.first().groups)
            val incoming = PrinterGroup("g", "Imported", setOf("b"))
            val restore = PendingRestore("2", listOf(incoming),
                io.github.hermesgadget.zhop.core.model.BackupSettings(amoled = true), false)
            store.restore(restore)
            assertEquals(listOf(incoming.copy(printerIds = setOf("a", "b")), other), store.settings.first().groups)
            assertTrue(store.settings.first().amoled)
            store.setAmoled(false)
            store.restore(restore) // process died after settings commit, before journal cleanup
            assertFalse(store.settings.first().amoled)
            store.restore(PendingRestore("3", emptyList(), null, true))
            assertTrue(store.settings.first().groups.isEmpty())
        }
    }

    @Test fun backupRejectsCorruptGroupsInsteadOfExportingEmptyList() = runBlocking {
        withStore { data ->
            data.edit { it[stringPreferencesKey("printer_groups")] = "invalid" }
            assertTrue(runCatching { SettingsStore(data).backupSnapshot() }.isFailure)
        }
    }

    @Test fun emptyStoreUsesAppDefaults() = runBlocking {
        withStore { data ->
            assertEquals(AppSettings(), SettingsStore(data).settings.first())
        }
    }

    @Test fun legacyFileKeepsEveryExistingSettingAndDoesNotWriteMigrationData() = runBlocking {
        val legacy = seedLegacyFile()
        val bytes = folder.root.resolve("zhop_settings.preferences_pb").readBytes().toList()
        withStore { data ->
            val settings = SettingsStore(data).settings.first()
            assertEquals(legacySettings, settings)
            assertFalse(settings.schedulingEnabled)
            assertNull(settings.quietHours)
            assertNull(settings.offPeakWindow)
            assertNull(settings.lowSpoolThresholdPercent)
            assertTrue(settings.printerNotificationOverrides.isEmpty())
            assertTrue(settings.customTemperaturePresets.isEmpty())
            assertTrue(settings.macroPreferences.isEmpty())
            assertFalse(settings.cameraTemperatureOverlayEnabled)
            assertFalse(settings.automaticBackup.enabled)
            assertFalse(settings.automaticBackup.includeSecrets)
            assertNull(settings.automaticBackup.destinationTreeUri)
            assertEquals(7, settings.automaticBackup.retentionCount)
            assertEquals(legacy, data.data.first())
        }
        assertEquals(bytes, folder.root.resolve("zhop_settings.preferences_pb").readBytes().toList())
    }

    @Test fun featureSettingsSurviveReopenWithoutChangingLegacyOrUnknownKeys() = runBlocking {
        val legacy = seedLegacyFile()
        val overrides = PrinterNotificationOverrides(notifyErrors = false, notifyStatusMessages = true)
        val muted = PrinterNotificationOverrides(muted = true)
        val preset = TemperaturePreset("preset-1", "PETG fast", nozzle = 240, bed = 80)
        val quiet = LocalTimeWindow(22 * 60, 7 * 60)
        val offPeak = LocalTimeWindow(30, 5 * 60)
        val backup = AutomaticBackupSettings(
            enabled = true,
            destinationTreeUri = "content://example.test/tree/backups",
            intervalDays = 3,
            retentionCount = 4,
            lastSuccessAtEpochMillis = 1_799_000_000_000,
            lastFailureAtEpochMillis = 1_799_100_000_000,
            lastFailureReason = "Folder permission expired",
            nextRunAtEpochMillis = 1_799_200_000_000,
        )
        val macros = MacroPreferences(favourites = listOf("PARK", "LIGHT"), recent = listOf("LIGHT"), order = listOf("LIGHT", "PARK"))
        withStore { data ->
            SettingsStore(data).apply {
                setPrinterNotificationOverrides("p1", overrides)
                setPrinterNotificationOverrides("p2", muted)
                setLowSpoolThresholdPercent(15)
                setCustomTemperaturePresets(listOf(preset))
                setQuietHours(quiet)
                setOffPeakWindow(offPeak)
                setSchedulingEnabled(true)
                setCameraTemperatureOverlayEnabled(true)
                setAutomaticBackup(backup)
                setMacroPreferences("p1", macros)
            }
        }
        withStore { data ->
            val store = SettingsStore(data)
            assertEquals(
                legacySettings.copy(
                    printerNotificationOverrides = mapOf("p1" to overrides, "p2" to muted),
                    lowSpoolThresholdPercent = 15,
                    customTemperaturePresets = listOf(preset),
                    quietHours = quiet,
                    offPeakWindow = offPeak,
                    schedulingEnabled = true,
                    cameraTemperatureOverlayEnabled = true,
                    automaticBackup = backup,
                    macroPreferences = mapOf("p1" to macros),
                ),
                store.settings.first(),
            )
            val raw = data.data.first().asMap()
            assertEquals(legacy.asMap(), raw.filterKeys { it in legacy.asMap() })
        }
    }

    @Test fun clearingFeatureSettingsDoesNotChangeAnotherPrinter() = runBlocking {
        withStore { data ->
            val store = SettingsStore(data)
            val muted = PrinterNotificationOverrides(muted = true)
            store.setPrinterNotificationOverrides("p1", PrinterNotificationOverrides(notifyProgress = false))
            store.setPrinterNotificationOverrides("p2", muted)
            store.setMacroPreferences("p1", MacroPreferences(recent = listOf("PARK")))
            store.setLowSpoolThresholdPercent(0)
            assertEquals(0, store.settings.first().lowSpoolThresholdPercent)
            store.setQuietHours(LocalTimeWindow(0, 60))
            store.setOffPeakWindow(LocalTimeWindow(0, 60))

            store.setPrinterNotificationOverrides("p1", null)
            store.setMacroPreferences("p1", null)
            store.setLowSpoolThresholdPercent(null)
            store.setQuietHours(null)
            store.setOffPeakWindow(null)
            assertEquals(AppSettings(printerNotificationOverrides = mapOf("p2" to muted)), store.settings.first())
        }
    }

    @Test fun malformedFeaturePayloadFallsBackWithoutResettingOtherSettings() = runBlocking {
        seedLegacyFile()
        withStore { data ->
            data.edit {
                it[stringPreferencesKey("printer_notification_overrides")] = "not JSON"
                it[stringPreferencesKey("quiet_hours")] = """{"startMinuteOfDay":60,"endMinuteOfDay":1440}"""
                it[intPreferencesKey("low_spool_threshold_percent")] = 101
                it[stringPreferencesKey("automatic_backup")] = """{"retentionCount":2,"futureOption":true}"""
                it[stringPreferencesKey("custom_temperature_presets")] = """[{"id":"p1","name":"PLA","nozzle":210,"bed":60}]"""
            }
            assertEquals(
                legacySettings.copy(
                    automaticBackup = AutomaticBackupSettings(retentionCount = 2),
                    customTemperaturePresets = listOf(TemperaturePreset("p1", "PLA", 210, 60)),
                ),
                SettingsStore(data).settings.first(),
            )
        }
    }

    @Test fun outOfRangeSpoolThresholdDoesNotOverwriteSavedValue() = runBlocking {
        withStore { data ->
            val store = SettingsStore(data)
            store.setLowSpoolThresholdPercent(100)
            try {
                store.setLowSpoolThresholdPercent(101)
                org.junit.Assert.fail("Accepted a threshold above 100 percent")
            } catch (_: IllegalArgumentException) {
                assertEquals(100, store.settings.first().lowSpoolThresholdPercent)
            }
        }
    }

    @Test fun backupStatusUpdateKeepsConfiguration() = runBlocking {
        withStore { data ->
            val store = SettingsStore(data)
            val config = AutomaticBackupSettings(destinationTreeUri = "content://example.test/tree/backups", retentionCount = 3)
            store.setAutomaticBackup(config)
            store.updateAutomaticBackup { it.copy(lastSuccessAtEpochMillis = 1_799_000_000_000) }
            assertEquals(config.copy(lastSuccessAtEpochMillis = 1_799_000_000_000), store.settings.first().automaticBackup)
        }
    }

    private val legacySettings = AppSettings(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        amoled = true,
        monitoringEnabled = true,
        keepScreenAwake = true,
        notifyPrintStarted = false,
        notifyPrintFinished = false,
        notifyPrintPaused = false,
        notifyErrors = false,
        notifyStatusMessages = true,
        notifyProgress = false,
        progressNotifyStep = 5,
        notifyCameraImage = false,
        groups = listOf(PrinterGroup("g1", "Test group", setOf("p1"))),
    )

    // Write the v0.3.2 keys and payload directly so this fixture cannot drift with the reader.
    private suspend fun seedLegacyFile(): Preferences = withStore { data ->
        data.edit {
            it[stringPreferencesKey("theme_mode")] = "dark"
            it[booleanPreferencesKey("dynamic_color")] = false
            it[booleanPreferencesKey("amoled")] = true
            it[booleanPreferencesKey("monitoring_enabled")] = true
            it[booleanPreferencesKey("keep_screen_awake")] = true
            it[booleanPreferencesKey("notify_print_started")] = false
            it[booleanPreferencesKey("notify_print_finished")] = false
            it[booleanPreferencesKey("notify_print_paused")] = false
            it[booleanPreferencesKey("notify_errors")] = false
            it[booleanPreferencesKey("notify_status_messages")] = true
            it[booleanPreferencesKey("notify_progress")] = false
            it[intPreferencesKey("progress_notify_step")] = 3
            it[booleanPreferencesKey("notify_camera_image")] = false
            it[stringPreferencesKey("printer_groups")] = """[{"id":"g1","name":"Test group","printerIds":["p1"]}]"""
            it[stringPreferencesKey("unrelated_key")] = "unchanged"
        }
    }

    private suspend fun <T> withStore(block: suspend (DataStore<Preferences>) -> T): T {
        val job = SupervisorJob()
        val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            folder.root.resolve("zhop_settings.preferences_pb")
        }
        return try {
            block(data)
        } finally {
            job.cancelAndJoin()
        }
    }
}
