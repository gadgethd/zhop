package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.UpdateInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemSheet(
    maintenance: List<MaintenanceItem>,
    updates: List<UpdateInfo>,
    loading: Boolean,
    canPerformMaintenance: Boolean,
    onPerformMaintenance: (MaintenanceItem) -> Unit,
    canShowConfig: Boolean,
    onShowConfig: () -> Unit,
    localMaintenance: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("System", style = MaterialTheme.typography.headlineSmall)
            if (loading) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
            }
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            if (updates.isEmpty() && !loading) {
                Text("No update information", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            updates.forEach { update ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(update.component, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            listOfNotNull(update.currentVersion, update.latestVersion).joinToString(" → "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (update.updateAvailable) "Update" else "Current",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (update.updateAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text("Maintenance", style = MaterialTheme.typography.titleMedium)
            if (maintenance.isEmpty() && !loading) {
                Text("No maintenance schedule reported", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            maintenance.forEach { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.name, style = MaterialTheme.typography.bodyMedium)
                        val label = when {
                            item.due -> "Due"
                            item.warning -> "Soon"
                            else -> "OK"
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                item.due -> MaterialTheme.colorScheme.error
                                item.warning -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    item.detail?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (canPerformMaintenance) {
                        TextButton(onClick = { onPerformMaintenance(item) }) { Text("Mark done") }
                    }
                }
            }
            localMaintenance?.invoke()
            if (canShowConfig) {
                TextButton(onClick = onShowConfig) { Text("View Klipper config") }
            }
            Text("", modifier = Modifier.padding(12.dp))
        }
    }
}
