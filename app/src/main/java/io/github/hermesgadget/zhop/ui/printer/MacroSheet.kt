package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.model.Macro

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroSheet(
    macros: List<Macro>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onRun: (Macro, Map<String, String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Macro?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val filtered = macros.filter {
        (query.isNotBlank() || !it.name.startsWith("_")) &&
            (query.isBlank() || it.name.contains(query, ignoreCase = true) ||
                it.description?.contains(query, ignoreCase = true) == true)
    }

    pending?.let { macro ->
        MacroParameterDialog(
            macro = macro,
            onDismiss = { pending = null },
            onRun = { params ->
                pending = null
                onRun(macro, params)
                onDismiss()
            },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Macros", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Tap to run. Macros with parameters ask for values first.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search macros") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (loading && macros.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
            } else if (filtered.isEmpty()) {
                Text("No matching macros", modifier = Modifier.padding(24.dp))
            } else {
                LazyColumn {
                    val grouped = filtered.groupBy { it.group.ifBlank { "Default" } }
                    grouped.forEach { (group, groupMacros) ->
                        item(key = "group-$group") {
                            Text(
                                group,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        items(groupMacros, key = { it.name }) { macro ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (macro.parameters.isEmpty()) {
                                        onRun(macro, emptyMap())
                                        onDismiss()
                                    } else {
                                        pending = macro
                                    }
                                }.padding(vertical = 12.dp),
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
                                    Text("params", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    item { Text("", modifier = Modifier.padding(24.dp)) }
                }
            }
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
            TextButton(onClick = { onRun(values.toMap()) }) { Text("Run") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun <K, V> Map<K, V>.toMutableStateMapOf(): androidx.compose.runtime.snapshots.SnapshotStateMap<K, V> =
    androidx.compose.runtime.mutableStateMapOf<K, V>().apply { putAll(this@toMutableStateMapOf) }
