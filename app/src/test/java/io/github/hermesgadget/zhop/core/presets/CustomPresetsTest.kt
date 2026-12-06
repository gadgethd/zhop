package io.github.hermesgadget.zhop.core.presets

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.github.hermesgadget.zhop.core.data.SettingsStore
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CustomPresetsTest {
    @get:Rule val folder = TemporaryFolder()

    private val custom = TemperaturePreset("custom-1", "PA-CF", 280, 90)

    @Test fun builtInsRemainAndCustomPresetsAppendInStorageOrder() {
        val second = TemperaturePreset("custom-2", "TPU", 230, 50)
        val all = CustomPresets.all(listOf(custom, second))
        assertEquals(listOf("PLA", "PETG", "ABS", "PA-CF", "TPU"), all.map { it.name })
        assertEquals(listOf(210, 60), listOf(all[0].nozzle, all[0].bed))
        assertEquals(listOf(240, 80), listOf(all[1].nozzle, all[1].bed))
        assertEquals(listOf(250, 100), listOf(all[2].nozzle, all[2].bed))
        assertEquals(listOf(custom, second), all.drop(3))
    }

    @Test fun createAppendsTrimmedPresetWithGeneratedId() {
        val draft = PresetDraft(name = "  PA6-CF  ", nozzle = " 280 ", bed = "90", customGcode = "  M900 K0.05 \n")
        val result = CustomPresets.save(draft, listOf(custom)) { "custom-2" }
        assertTrue(result is PresetSaveResult.Saved)
        result as PresetSaveResult.Saved
        assertEquals("custom-2", result.preset.id)
        assertEquals("PA6-CF", result.preset.name)
        assertEquals(280, result.preset.nozzle)
        assertEquals(90, result.preset.bed)
        assertEquals("M900 K0.05", result.preset.customGcode)
        assertEquals(listOf(custom, result.preset), result.presets)
    }

    @Test fun blankCustomGcodeIsStoredAsNull() {
        val result = CustomPresets.save(PresetDraft(name = "PET", nozzle = "230", bed = "70", customGcode = "   "), emptyList()) {
            "custom-2"
        }
        assertTrue(result is PresetSaveResult.Saved)
        assertNull((result as PresetSaveResult.Saved).preset.customGcode)
    }

    @Test fun editKeepsIdAndPosition() {
        val middle = TemperaturePreset("custom-2", "Old name", 200, 50)
        val other = TemperaturePreset("custom-3", "TPU", 230, 50)
        val draft = CustomPresets.draftOf(middle).copy(name = "New name", nozzle = "215", bed = "55")
        val result = CustomPresets.save(draft, listOf(custom, middle, other)) { "unused" }
        result as PresetSaveResult.Saved
        assertEquals("custom-2", result.preset.id)
        assertEquals(listOf("custom-1", "custom-2", "custom-3"), result.presets.map { it.id })
        assertEquals("New name", result.presets[1].name)
        assertEquals(listOf(custom, result.preset, other), result.presets)
    }

    @Test fun rejectsBlankTooLongAndDuplicateNames() {
        val blank = CustomPresets.save(PresetDraft(name = " ", nozzle = "210", bed = "60"), emptyList())
        assertEquals(PresetError.BLANK_NAME, (blank as PresetSaveResult.Invalid).errors[PresetField.NAME])

        val long = CustomPresets.save(
            PresetDraft(name = "x".repeat(CustomPresets.MAX_NAME_LENGTH + 1), nozzle = "210", bed = "60"),
            emptyList(),
        )
        assertEquals(PresetError.NAME_TOO_LONG, (long as PresetSaveResult.Invalid).errors[PresetField.NAME])

        // Built-in names are reserved, and custom names are unique ignoring case.
        val builtIn = CustomPresets.save(PresetDraft(name = "pla", nozzle = "210", bed = "60"), emptyList())
        assertEquals(PresetError.DUPLICATE_NAME, (builtIn as PresetSaveResult.Invalid).errors[PresetField.NAME])
        val duplicate = CustomPresets.save(PresetDraft(name = "pa-cf", nozzle = "210", bed = "60"), listOf(custom))
        assertEquals(PresetError.DUPLICATE_NAME, (duplicate as PresetSaveResult.Invalid).errors[PresetField.NAME])

        // Keeping the same name while editing the same preset is allowed.
        val same = CustomPresets.save(CustomPresets.draftOf(custom), listOf(custom))
        assertTrue(same is PresetSaveResult.Saved)
    }

    @Test fun rejectsMalformedAndOutOfRangeTemperatures() {
        val malformed = CustomPresets.save(PresetDraft(name = "X", nozzle = "hot", bed = ""), emptyList())
        malformed as PresetSaveResult.Invalid
        assertEquals(PresetError.NOZZLE_NOT_A_NUMBER, malformed.errors[PresetField.NOZZLE])
        assertEquals(PresetError.BED_NOT_A_NUMBER, malformed.errors[PresetField.BED])

        val low = CustomPresets.save(PresetDraft(name = "X", nozzle = "-1", bed = "-1"), emptyList())
        low as PresetSaveResult.Invalid
        assertEquals(PresetError.NOZZLE_OUT_OF_RANGE, low.errors[PresetField.NOZZLE])
        assertEquals(PresetError.BED_OUT_OF_RANGE, low.errors[PresetField.BED])

        val high = CustomPresets.save(PresetDraft(name = "X", nozzle = "301", bed = "121"), emptyList())
        high as PresetSaveResult.Invalid
        assertEquals(PresetError.NOZZLE_OUT_OF_RANGE, high.errors[PresetField.NOZZLE])
        assertEquals(PresetError.BED_OUT_OF_RANGE, high.errors[PresetField.BED])

        val bounds = CustomPresets.save(PresetDraft(name = "Bounds", nozzle = "300", bed = "120"), emptyList()) {
            "custom-bounds"
        }
        assertTrue(bounds is PresetSaveResult.Saved)
    }

    @Test fun generatedIdCannotShadowBuiltInOrExistingPreset() {
        val result = CustomPresets.save(PresetDraft(name = "Vendor PLA", nozzle = "205", bed = "55"), listOf(custom)) { "pla" }
        result as PresetSaveResult.Saved
        assertEquals("pla-2", result.preset.id)
    }

    @Test fun deleteRemovesOnlyTheSelectedPreset() {
        val other = TemperaturePreset("custom-2", "TPU", 230, 50)
        assertEquals(listOf(custom), CustomPresets.delete(listOf(custom, other), "custom-2"))
        assertEquals(listOf(custom, other), CustomPresets.delete(listOf(custom, other), "missing"))
    }

    @Test fun startCommandsSetNozzleThenBedThenOptionalGcode() {
        assertEquals(
            listOf(PrinterCommand.SetNozzleTarget(280), PrinterCommand.SetBedTarget(90)),
            custom.toStartCommands(),
        )
        assertEquals(
            listOf(
                PrinterCommand.SetNozzleTarget(280),
                PrinterCommand.SetBedTarget(90),
                PrinterCommand.RunGcode("M900 K0.05"),
            ),
            custom.copy(customGcode = "M900 K0.05").toStartCommands(),
        )
    }

    @Test fun savedPresetsSurviveStoreReopen() = runBlocking {
        withStore { data -> SettingsStore(data).setCustomTemperaturePresets(listOf(custom)) }
        withStore { data ->
            assertEquals(listOf(custom), SettingsStore(data).settings.first().customTemperaturePresets)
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
