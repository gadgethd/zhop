package io.github.hermesgadget.zhop.core.presets

import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import java.util.UUID

/**
 * The presets every printer keeps. Their ids are reserved so a custom preset can never shadow
 * one of them in the persisted list.
 */
val BuiltInTemperaturePresets: List<TemperaturePreset> = listOf(
    TemperaturePreset("pla", "PLA", 210, 60),
    TemperaturePreset("petg", "PETG", 240, 80),
    TemperaturePreset("abs", "ABS", 250, 100),
)

enum class PresetField { NAME, NOZZLE, BED }

enum class PresetError {
    BLANK_NAME,
    NAME_TOO_LONG,
    DUPLICATE_NAME,
    NOZZLE_NOT_A_NUMBER,
    NOZZLE_OUT_OF_RANGE,
    BED_NOT_A_NUMBER,
    BED_OUT_OF_RANGE,
}

/** Text fields stay strings so the editor can point at the exact field that is invalid. */
data class PresetDraft(
    val id: String? = null,
    val name: String = "",
    val nozzle: String = "",
    val bed: String = "",
    val customGcode: String = "",
)

sealed interface PresetSaveResult {
    data class Saved(val preset: TemperaturePreset, val presets: List<TemperaturePreset>) : PresetSaveResult

    data class Invalid(val errors: Map<PresetField, PresetError>) : PresetSaveResult
}

/**
 * Pure create/edit/delete logic for the globally stored custom temperature presets.
 *
 * The built-ins stay out of storage; [all] appends saved presets to them in storage order. Values
 * use the same limits as the manual temperature controls (0–300 °C nozzle, 0–120 °C bed).
 */
object CustomPresets {
    val nozzleRange = 0..300
    val bedRange = 0..120
    const val MAX_NAME_LENGTH = 40

    fun all(custom: List<TemperaturePreset>): List<TemperaturePreset> = BuiltInTemperaturePresets + custom

    fun draftOf(preset: TemperaturePreset?): PresetDraft = if (preset == null) {
        PresetDraft()
    } else {
        PresetDraft(
            id = preset.id,
            name = preset.name,
            nozzle = preset.nozzle.toString(),
            bed = preset.bed.toString(),
            customGcode = preset.customGcode.orEmpty(),
        )
    }

    /**
     * Validates [draft] against every preset the user can see, then creates or replaces it.
     * A new preset gets an id from [idFactory]; editing keeps the original id and position.
     */
    fun save(
        draft: PresetDraft,
        existing: List<TemperaturePreset>,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): PresetSaveResult {
        val errors = linkedMapOf<PresetField, PresetError>()
        val name = draft.name.trim()
        if (name.isEmpty()) {
            errors[PresetField.NAME] = PresetError.BLANK_NAME
        } else if (name.length > MAX_NAME_LENGTH) {
            errors[PresetField.NAME] = PresetError.NAME_TOO_LONG
        } else if ((BuiltInTemperaturePresets + existing).any {
                it.id != draft.id && it.name.equals(name, ignoreCase = true)
            }
        ) {
            errors[PresetField.NAME] = PresetError.DUPLICATE_NAME
        }

        val nozzle = draft.nozzle.trim().toIntOrNull()
        if (nozzle == null) {
            errors[PresetField.NOZZLE] = PresetError.NOZZLE_NOT_A_NUMBER
        } else if (nozzle !in nozzleRange) {
            errors[PresetField.NOZZLE] = PresetError.NOZZLE_OUT_OF_RANGE
        }

        val bed = draft.bed.trim().toIntOrNull()
        if (bed == null) {
            errors[PresetField.BED] = PresetError.BED_NOT_A_NUMBER
        } else if (bed !in bedRange) {
            errors[PresetField.BED] = PresetError.BED_OUT_OF_RANGE
        }

        if (errors.isNotEmpty()) return PresetSaveResult.Invalid(errors)

        val preset = TemperaturePreset(
            id = draft.id?.takeIf { it.isNotBlank() } ?: uniqueId(existing, idFactory),
            name = name,
            nozzle = nozzle!!,
            bed = bed!!,
            customGcode = draft.customGcode.trim().takeIf { it.isNotEmpty() },
        )
        val updated = if (existing.any { it.id == preset.id }) {
            existing.map { if (it.id == preset.id) preset else it }
        } else {
            existing + preset
        }
        return PresetSaveResult.Saved(preset, updated)
    }

    fun delete(existing: List<TemperaturePreset>, id: String): List<TemperaturePreset> =
        existing.filterNot { it.id == id }

    private fun uniqueId(existing: List<TemperaturePreset>, factory: () -> String): String {
        val reserved = (BuiltInTemperaturePresets + existing).mapTo(mutableSetOf()) { it.id }
        val base = factory().trim().ifEmpty { UUID.randomUUID().toString() }
        var candidate = base
        var suffix = 2
        while (candidate in reserved) candidate = "$base-${suffix++}"
        return candidate
    }
}

/** Applies nozzle, then bed, then optional custom G-code, matching the old built-in chip behavior. */
fun TemperaturePreset.toStartCommands(): List<PrinterCommand> = buildList {
    add(PrinterCommand.SetNozzleTarget(nozzle))
    add(PrinterCommand.SetBedTarget(bed))
    customGcode?.takeIf { it.isNotBlank() }?.let { add(PrinterCommand.RunGcode(it)) }
}
