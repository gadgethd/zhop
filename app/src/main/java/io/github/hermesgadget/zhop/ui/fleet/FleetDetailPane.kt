package io.github.hermesgadget.zhop.ui.fleet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.ui.rememberWindowLayout
import io.github.hermesgadget.zhop.ui.components.AdaptiveTwoPane
import io.github.hermesgadget.zhop.ui.printer.FleetPrintOperation
import io.github.hermesgadget.zhop.ui.printer.PrinterDetailScreen
import io.github.hermesgadget.zhop.ui.rememberAppViewModel

/**
 * Wide-screen fleet: the list and the selected printer share one screen.
 * Selection is local state, so opening a printer does not push a new route.
 */
@Composable
internal fun FleetDetailPane(
    keepScreenAwake: Boolean,
    fleetPrint: FleetPrintOperation,
    initialSelectedId: String?,
    onAddPrinter: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
    viewModel: FleetViewModel = rememberAppViewModel { FleetViewModel(it.repository, it.settingsStore) },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selectedId by rememberSaveable { mutableStateOf(initialSelectedId) }

    LaunchedEffect(initialSelectedId) {
        if (initialSelectedId != null) selectedId = initialSelectedId
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }
    BackHandler(enabled = selectedId != null) { selectedId = null }

    val layout = rememberWindowLayout()
    AdaptiveTwoPane(
        layout = layout,
        firstPaneWidth = 360.dp,
        first = {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    FleetTopBar(
                        state = state,
                        onAddPrinter = onAddPrinter,
                        onSettings = onSettings,
                    )
                    FleetListContent(
                        state = state,
                        viewModel = viewModel,
                        onOpenPrinter = { selectedId = it },
                    )
                }
                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        },
        second = {
            val printerId = selectedId
            if (printerId == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.fleet_select_printer),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                PrinterDetailScreen(
                    printerId = printerId,
                    keepScreenAwake = keepScreenAwake,
                    onBack = { selectedId = null },
                    fleetPrint = fleetPrint,
                    showBackButton = false,
                )
            }
        },
    )
}
