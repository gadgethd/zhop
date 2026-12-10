package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import io.github.hermesgadget.zhop.core.presets.CustomPresets
import io.github.hermesgadget.zhop.core.presets.PresetDraft
import io.github.hermesgadget.zhop.core.presets.PresetError
import io.github.hermesgadget.zhop.core.presets.PresetField
import io.github.hermesgadget.zhop.core.presets.PresetSaveResult

/**
 * Self-contained editor for the global custom temperature presets. The caller persists
 * [onSave]'s list (SettingsStore.setCustomTemperaturePresets) and passes it back in; the sheet
 * keeps a local copy so it updates immediately even before the store emits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemperaturePresetsSheet(
    customPresets: List<TemperaturePreset>,
    onSave: (List<TemperaturePreset>) -> Unit,
    onDismiss: () -> Unit,
) {
    var presets by remember(customPresets) { mutableStateOf(customPresets) }
    var editing by remember { mutableStateOf<TemperaturePreset?>(null) }
    var adding by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<TemperaturePreset?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun save(updated: List<TemperaturePreset>) {
        presets = updated
        onSave(updated)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        if (adding || editing != null) {
            PresetForm(
                initial = editing,
                existing = presets,
                onSave = { updated ->
                    save(updated)
                    adding = false
                    editing = null
                },
                onCancel = {
                    adding = false
                    editing = null
                },
            )
        } else {
            PresetList(
                presets = presets,
                onAdd = { adding = true },
                onEdit = { editing = it },
                onDelete = { pendingDelete = it },
            )
        }
    }

    pendingDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.printer_delete_named_title, preset.name)) },
            text = { Text(stringResource(R.string.printer_delete_preset_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    save(CustomPresets.delete(presets, preset.id))
                }) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun PresetList(
    presets: List<TemperaturePreset>,
    onAdd: () -> Unit,
    onEdit: (TemperaturePreset) -> Unit,
    onDelete: (TemperaturePreset) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.printer_temperature_presets), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.printer_presets_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.printer_builtin), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            CustomPresets.all(emptyList())
                .map { stringResource(R.string.printer_preset_summary, it.name, it.nozzle, it.bed) }
                .joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.printer_custom), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.printer_add_preset))
            }
        }
        if (presets.isEmpty()) {
            Text(
                stringResource(R.string.printer_presets_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            presets.forEach { preset ->
                PresetRow(preset, onEdit = { onEdit(preset) }, onDelete = { onDelete(preset) })
            }
        }
    }
}

@Composable
private fun PresetRow(
    preset: TemperaturePreset,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(preset.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (preset.customGcode.isNullOrBlank()) {
                    stringResource(R.string.printer_preset_temps, preset.nozzle, preset.bed)
                } else {
                    stringResource(R.string.printer_preset_temps_gcode, preset.nozzle, preset.bed)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.printer_edit_preset, preset.name))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.printer_delete_preset, preset.name))
        }
    }
}

@Composable
private fun PresetForm(
    initial: TemperaturePreset?,
    existing: List<TemperaturePreset>,
    onSave: (List<TemperaturePreset>) -> Unit,
    onCancel: () -> Unit,
) {
    var draft by remember(initial?.id) { mutableStateOf(CustomPresets.draftOf(initial)) }
    var errors by remember(initial?.id) { mutableStateOf(emptyMap<PresetField, PresetError>()) }

    fun clearError(field: PresetField) {
        if (field in errors) errors = errors - field
    }

    fun submit() {
        when (val result = CustomPresets.save(draft, existing)) {
            is PresetSaveResult.Saved -> onSave(result.presets)
            is PresetSaveResult.Invalid -> errors = result.errors
        }
    }

    val nameError = errors[PresetField.NAME]
    val nozzleError = errors[PresetField.NOZZLE]
    val bedError = errors[PresetField.BED]

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (initial == null) stringResource(R.string.printer_add_temperature_preset) else stringResource(R.string.printer_edit_temperature_preset, initial.name),
            style = MaterialTheme.typography.headlineSmall,
        )
        OutlinedTextField(
            value = draft.name,
            onValueChange = {
                draft = draft.copy(name = it)
                clearError(PresetField.NAME)
            },
            label = { Text(stringResource(R.string.common_name)) },
            singleLine = true,
            isError = nameError != null,
            supportingText = if (nameError == null) null else {
                { Text(nameError.message()) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.nozzle,
                onValueChange = {
                    draft = draft.copy(nozzle = it)
                    clearError(PresetField.NOZZLE)
                },
                label = { Text(stringResource(R.string.printer_nozzle_celsius)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = nozzleError != null,
                supportingText = if (nozzleError == null) null else {
                    { Text(nozzleError.message()) }
                },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = draft.bed,
                onValueChange = {
                    draft = draft.copy(bed = it)
                    clearError(PresetField.BED)
                },
                label = { Text(stringResource(R.string.printer_bed_celsius)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = bedError != null,
                supportingText = if (bedError == null) null else {
                    { Text(bedError.message()) }
                },
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            stringResource(
                R.string.printer_preset_range,
                CustomPresets.nozzleRange.first,
                CustomPresets.nozzleRange.last,
                CustomPresets.bedRange.first,
                CustomPresets.bedRange.last,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draft.customGcode,
            onValueChange = { draft = draft.copy(customGcode = it) },
            label = { Text(stringResource(R.string.printer_custom_gcode_optional)) },
            supportingText = { Text(stringResource(R.string.printer_custom_gcode_hint)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
            Spacer(Modifier.width(8.dp))
            Button(onClick = ::submit) { Text(stringResource(R.string.printer_save_preset)) }
        }
    }
}

@Composable
private fun PresetError.message(): String = when (this) {
    PresetError.BLANK_NAME -> stringResource(R.string.printer_error_enter_name)
    PresetError.NAME_TOO_LONG -> pluralStringResource(R.plurals.printer_error_name_too_long, CustomPresets.MAX_NAME_LENGTH, CustomPresets.MAX_NAME_LENGTH)
    PresetError.DUPLICATE_NAME -> stringResource(R.string.printer_error_duplicate_name)
    PresetError.NOZZLE_NOT_A_NUMBER -> stringResource(R.string.printer_error_whole_number)
    PresetError.NOZZLE_OUT_OF_RANGE ->
        stringResource(R.string.printer_error_range, CustomPresets.nozzleRange.first, CustomPresets.nozzleRange.last)
    PresetError.BED_NOT_A_NUMBER -> stringResource(R.string.printer_error_whole_number)
    PresetError.BED_OUT_OF_RANGE -> stringResource(R.string.printer_error_range, CustomPresets.bedRange.first, CustomPresets.bedRange.last)
}
