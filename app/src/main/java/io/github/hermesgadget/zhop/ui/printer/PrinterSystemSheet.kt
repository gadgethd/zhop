package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot

@Composable
fun PrinterSystemSheet(
    viewModel: PrinterDetailViewModel,
    snapshot: PrinterSnapshot,
    onDismiss: () -> Unit,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val maintenance by viewModel.maintenance.collectAsStateWithLifecycle()
    val updates by viewModel.updates.collectAsStateWithLifecycle()
    val loading by viewModel.loadingSystem.collectAsStateWithLifecycle()
    val configText by viewModel.configText.collectAsStateWithLifecycle()
    val loadingConfig by viewModel.loadingConfig.collectAsStateWithLifecycle()
    var showConfig by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadSystem() }

    SystemSheet(
        maintenance = maintenance,
        updates = updates,
        loading = loading,
        canPerformMaintenance = Capability.MAINTENANCE_ACTION in snapshot.capabilities,
        onPerformMaintenance = viewModel::performMaintenance,
        canShowConfig = Capability.CONFIG in snapshot.capabilities,
        onShowConfig = {
            showConfig = true
            viewModel.loadConfig()
        },
        localMaintenance = profile?.let { printer -> { LocalMaintenanceCard(printer) } },
        onDismiss = onDismiss,
    )

    if (showConfig) {
        ConfigSheet(
            config = configText,
            loading = loadingConfig,
            onDismiss = { showConfig = false },
        )
    }
}
