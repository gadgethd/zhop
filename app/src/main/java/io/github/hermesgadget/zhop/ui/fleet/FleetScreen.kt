package io.github.hermesgadget.zhop.ui.fleet

import io.github.hermesgadget.zhop.BuildConfig

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            TopAppBar(
                title = {
                    Column {
                        Text("Zhop", style = MaterialTheme.typography.titleLarge)
                        if (state.total > 0) {
                            Text(
                                "${state.printing} printing · ${state.idle} idle · ${state.offline} offline",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onAddPrinter) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add printer")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.groups.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedGroupId == null,
                        onClick = { viewModel.setGroup(null) },
                        label = { Text("All groups") },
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
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            label = { Text("${filter.label} $count") },
                        )
                    }
                }
            }
            when {
                state.total == 0 -> {
                    EmptyState(
                        title = "No printers yet",
                        body = "Add a Klipper printer through Moonraker, or import Bambu printers from Bambuddy.",
                        modifier = Modifier.padding(top = 48.dp),
                    )
                    if (BuildConfig.DEBUG) {
                        TextButton(
                            onClick = viewModel::addDemoPrinter,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        ) {
                            Text("Load demo fleet")
                        }
                    }
                }
                state.cards.isEmpty() -> {
                    val emptyTitle = when (state.filter) {
                        FleetFilter.ALL -> "No printers in this group"
                        FleetFilter.PRINTING -> "No printers printing"
                        FleetFilter.IDLE -> "No printers idle"
                        FleetFilter.OFFLINE -> "No offline printers"
                    }
                    EmptyState(
                        title = emptyTitle,
                        body = "Choose another group or filter, or add a printer.",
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
}