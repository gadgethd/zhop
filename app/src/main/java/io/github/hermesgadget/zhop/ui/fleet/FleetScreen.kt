package io.github.hermesgadget.zhop.ui.fleet

import io.github.hermesgadget.zhop.BuildConfig

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ui.components.EmptyState
import io.github.hermesgadget.zhop.ui.components.PrinterCard
import io.github.hermesgadget.zhop.ui.rememberAppViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetScreen(
    onAddPrinter: () -> Unit,
    onOpenPrinter: (String) -> Unit,
    onSettings: () -> Unit,
    viewModel: FleetViewModel = rememberAppViewModel { FleetViewModel(it.repository, it.settingsStore) },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        topBar = {
            FleetTopBar(
                state = state,
                onAddPrinter = onAddPrinter,
                onSettings = onSettings,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        FleetListContent(
            state = state,
            viewModel = viewModel,
            onOpenPrinter = onOpenPrinter,
            modifier = Modifier.padding(padding),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FleetListContent(
    state: FleetUiState,
    viewModel: FleetViewModel,
    onOpenPrinter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        if (state.groups.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = state.selectedGroupId == null,
                    onClick = { viewModel.setGroup(null) },
                    label = { Text(stringResource(R.string.fleet_all_groups)) },
                )
                state.groups.forEach { group ->
                    FilterChip(
                        selected = state.selectedGroupId == group.id,
                        onClick = { viewModel.setGroup(group.id) },
                        label = { Text(group.name) },
                    )
                }
            }
        }
        if (state.total > 0) {
            FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FleetFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        FleetFilter.ALL -> state.total
                        FleetFilter.PRINTING -> state.printing
                        FleetFilter.IDLE -> state.idle
                        FleetFilter.OFFLINE -> state.offline
                    }
                    FilterChip(
                        selected = state.filter == filter,
                        onClick = { viewModel.setFilter(filter) },
                        label = {
                            Text(
                                stringResource(
                                    R.string.fleet_filter_label_count,
                                    stringResource(
                                        when (filter) {
                                            FleetFilter.ALL -> R.string.fleet_filter_all
                                            FleetFilter.PRINTING -> R.string.fleet_filter_printing
                                            FleetFilter.IDLE -> R.string.fleet_filter_idle
                                            FleetFilter.OFFLINE -> R.string.fleet_filter_offline
                                        },
                                    ),
                                    count,
                                ),
                            )
                        },
                    )
                }
            }
        }
        when {
            state.total == 0 -> {
                EmptyState(
                    title = stringResource(R.string.fleet_no_printers_title),
                    body = stringResource(R.string.fleet_no_printers_body),
                    modifier = Modifier.padding(top = 48.dp),
                )
                if (BuildConfig.DEBUG) {
                    TextButton(
                        onClick = viewModel::addDemoPrinter,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    ) {
                        Text(stringResource(R.string.fleet_load_demo_fleet))
                    }
                }
            }
            state.cards.isEmpty() -> {
                val emptyTitle = stringResource(
                    when (state.filter) {
                        FleetFilter.ALL -> R.string.fleet_no_printers_group
                        FleetFilter.PRINTING -> R.string.fleet_no_printers_printing
                        FleetFilter.IDLE -> R.string.fleet_no_printers_idle
                        FleetFilter.OFFLINE -> R.string.fleet_no_offline_printers
                    },
                )
                EmptyState(
                    title = emptyTitle,
                    body = stringResource(R.string.fleet_empty_filter_body),
                    modifier = Modifier.padding(top = 32.dp),
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 300.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(state.cards, key = { it.profile.id }) { card ->
                    PrinterCard(
                        profile = card.profile,
                        snapshot = card.snapshot,
                        onClick = { onOpenPrinter(card.profile.id) },
                        onPauseResume = { viewModel.togglePause(card.profile, card.snapshot) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetTopBar(
    state: FleetUiState,
    onAddPrinter: () -> Unit,
    onSettings: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                if (state.total > 0) {
                    Text(
                        stringResource(R.string.fleet_status_summary, state.printing, state.idle, state.offline),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onAddPrinter) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.fleet_add_printer))
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.common_settings))
            }
        },
    )
}
