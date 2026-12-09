package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.macros.MacroUsage
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MacroPreferences

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MacroSheet(
    macros: List<Macro>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onRun: (Macro, Map<String, String>) -> Unit,
    preferences: MacroPreferences = MacroPreferences(),
    onPreferencesChanged: (MacroPreferences) -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Macro?>(null) }
    var localPreferences by remember(preferences) { mutableStateOf(preferences) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun updatePreferences(updated: MacroPreferences) {
        localPreferences = updated
        onPreferencesChanged(updated)
    }

    fun run(macro: Macro, parameters: Map<String, String>) {
        updatePreferences(MacroUsage.recordRun(localPreferences, macro.name))
        onRun(macro, parameters)
        onDismiss()
    }

    fun select(macro: Macro) {
        if (macro.parameters.isEmpty()) run(macro, emptyMap()) else pending = macro
    }

    // Unchanged discovery rule: hide underscore-prefixed macros unless the user is searching.
    val filtered = macros.filter {
        (query.isNotBlank() || !it.name.startsWith("_")) &&
            (query.isBlank() || it.name.contains(query, ignoreCase = true) ||
                it.description?.contains(query, ignoreCase = true) == true)
    }
    val recent = if (query.isBlank()) MacroUsage.recentMacros(filtered, localPreferences) else emptyList()

    pending?.let { macro ->
        MacroParameterDialog(
            macro = macro,
            onDismiss = { pending = null },
            onRun = { params ->
                pending = null
                run(macro, params)
            },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.printer_macros), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.printer_macros_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.printer_search_macros)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            when {
                loading && macros.isEmpty() -> {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
                }
                macros.isEmpty() -> {
                    Text(
                        stringResource(R.string.printer_macros_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
                filtered.isEmpty() -> {
                    Text(
                        if (query.isBlank()) stringResource(R.string.printer_macros_none_visible)
                        else stringResource(R.string.printer_macros_no_match, query),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
                else -> {
                    if (recent.isNotEmpty()) {
                        Text(
                            stringResource(R.string.printer_recent),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            recent.forEach { macro ->
                                FilterChip(
                                    selected = false,
                                    onClick = { select(macro) },
                                    label = { Text(macro.name) },
                                )
                            }
                        }
                    }
                    LazyColumn {
                        // Existing Macro.group sections are preserved; MacroUsage only orders within them.
                        MacroUsage.groupedForDisplay(filtered, localPreferences).forEach { group ->
                            item(key = "group-${group.name}") {
                                Text(
                                    group.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                )
                            }
                            items(group.macros, key = { it.name }) { macro ->
                                MacroRow(
                                    macro = macro,
                                    favourite = MacroUsage.isFavourite(localPreferences, macro.name),
                                    onSelect = { select(macro) },
                                    onToggleFavourite = {
                                        updatePreferences(MacroUsage.toggleFavourite(localPreferences, macro.name))
                                    },
                                )
                            }
                        }
                        item { Text("", modifier = Modifier.padding(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroRow(
    macro: Macro,
    favourite: Boolean,
    onSelect: () -> Unit,
    onToggleFavourite: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(macro.name, style = MaterialTheme.typography.bodyLarge)
            macro.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (macro.parameters.isNotEmpty()) {
            Text(stringResource(R.string.printer_macro_params), style = MaterialTheme.typography.labelSmall)
        }
        IconButton(onClick = onToggleFavourite) {
            Icon(
                if (favourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = if (favourite) {
                    stringResource(R.string.printer_unfavourite_macro, macro.name)
                } else {
                    stringResource(R.string.printer_favourite_macro, macro.name)
                },
                tint = if (favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MacroParameterDialog(
    macro: Macro,
    onDismiss: () -> Unit,
    onRun: (Map<String, String>) -> Unit,
) {
    val values = remember(macro) {
        macro.parameters.associate { it.name to (it.defaultValue ?: "") }.toMutableStateMapOf()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(macro.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                macro.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                macro.parameters.forEach { parameter ->
                    OutlinedTextField(
                        value = values[parameter.name].orEmpty(),
                        onValueChange = { values[parameter.name] = it },
                        label = { Text(parameter.name) },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRun(values.toMap()) }) { Text(stringResource(R.string.printer_run)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun <K, V> Map<K, V>.toMutableStateMapOf(): androidx.compose.runtime.snapshots.SnapshotStateMap<K, V> =
    androidx.compose.runtime.mutableStateMapOf<K, V>().apply { putAll(this@toMutableStateMapOf) }
