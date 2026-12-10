package io.github.hermesgadget.zhop.ui.printer

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.camera.cameraTemperatureText
import io.github.hermesgadget.zhop.core.camera.cameraViews
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.ui.PaneMode
import io.github.hermesgadget.zhop.core.ui.rememberWindowLayout
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.MacroPreferences
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.TimelapsePreferences
import io.github.hermesgadget.zhop.ui.components.LiveCamera
import io.github.hermesgadget.zhop.ui.components.StateChip
import io.github.hermesgadget.zhop.ui.rememberAppViewModel
import io.github.hermesgadget.zhop.ui.webcam.WebcamViewer
import kotlinx.coroutines.launch

private enum class DetailTab(@StringRes val titleRes: Int) {
    OVERVIEW(R.string.printer_tab_overview),
    CONTROLS(R.string.printer_tab_controls),
    FILES(R.string.printer_tab_files),
    JOBS(R.string.printer_tab_jobs),
    MATERIALS(R.string.printer_tab_materials),
    CONSOLE(R.string.printer_tab_console),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrinterDetailScreen(
    printerId: String,
    keepScreenAwake: Boolean = false,
    onBack: () -> Unit,
    fleetPrint: FleetPrintOperation,
    showBackButton: Boolean = true,
    viewModel: PrinterDetailViewModel = printerDetailViewModel(printerId),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as ZhopApplication
    val appSettings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val timelapsePreferences = appSettings.timelapsePreferences[printerId] ?: TimelapsePreferences()
    val timelapseState = rememberLocalTimelapseState(printerId, snapshot, timelapsePreferences)
    val scope = rememberCoroutineScope()
    val windowLayout = rememberWindowLayout()
    val console by viewModel.console.collectAsStateWithLifecycle()
    val cameras = snapshot.cameraViews()
    val primaryCamera = cameras.firstOrNull()
    val cameraOverlay = snapshot.cameraTemperatureText(appSettings.cameraTemperatureOverlayEnabled)
    var showWebcam by remember { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(keepScreenAwake, snapshot.state) {
        view.keepScreenOn = keepScreenAwake && snapshot.state == PrinterState.PRINTING
        onDispose { view.keepScreenOn = false }
    }

    val tabs = remember(snapshot.capabilities, profile?.driver) {
        buildList {
            add(DetailTab.OVERVIEW)
            add(DetailTab.CONTROLS)
            add(DetailTab.FILES)
            if (Capability.HISTORY in snapshot.capabilities) add(DetailTab.JOBS)
            if (Capability.AMS in snapshot.capabilities) add(DetailTab.MATERIALS)
            if (Capability.CONSOLE in snapshot.capabilities) add(DetailTab.CONSOLE)
        }
    }
    var selectedTabName by rememberSaveable { mutableStateOf(DetailTab.OVERVIEW.name) }
    val selectedTab = tabs.firstOrNull { it.name == selectedTabName } ?: tabs.first()
    LaunchedEffect(tabs, selectedTabName) {
        if (tabs.none { it.name == selectedTabName }) selectedTabName = tabs.first().name
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }

    var confirmStop by remember { mutableStateOf(false) }
    var confirmEstop by remember { mutableStateOf(false) }
    var showSystem by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    }
                },
                title = {
                    Text(profile?.name ?: stringResource(R.string.printer_printer), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    StateChip(snapshot, Modifier.padding(end = 8.dp))
                    val refreshAction: (() -> Unit)? = when (selectedTab) {
                        DetailTab.CONTROLS -> {
                            { viewModel.loadPins(); viewModel.loadPowerDevices(); viewModel.loadBedMesh() }
                        }
                        DetailTab.FILES -> viewModel::refreshFiles
                        DetailTab.JOBS -> {
                            { viewModel.loadJobs(); viewModel.loadTimelapses() }
                        }
                        DetailTab.MATERIALS -> viewModel::loadSpoolman
                        else -> null
                    }
                    refreshAction?.let { onRefresh ->
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.common_refresh))
                        }
                    }
                    IconButton(onClick = { showSystem = true }) {
                        Icon(Icons.Outlined.SystemUpdate, contentDescription = stringResource(R.string.printer_system_and_maintenance))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            primaryCamera?.let { camera ->
                LiveCamera(
                    streamUrl = camera.streamUrl,
                    snapshotUrl = camera.snapshotUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showWebcam = true },
                    rotationDegrees = camera.rotation,
                    flipHorizontal = camera.flipH,
                    flipVertical = camera.flipV,
                    temperatureOverlay = cameraOverlay,
                    contentDescription = stringResource(
                        R.string.printer_camera_description,
                        profile?.name ?: stringResource(R.string.printer_printer),
                    ),
                )
            }
            val largeText = LocalConfiguration.current.fontScale >= 1.15f
            if (windowLayout.paneMode == PaneMode.STACKED && windowLayout.horizontalHingeHeightDp > 0) {
                Spacer(Modifier.height(windowLayout.horizontalHingeHeightDp.dp))
            }
            if (largeText) {
                PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(selectedTab), edgePadding = 0.dp) {
                    tabs.forEach { tab ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTabName = tab.name },
                            text = { Text(stringResource(tab.titleRes), maxLines = 1) },
                        )
                    }
                }
            } else {
                PrimaryTabRow(selectedTabIndex = tabs.indexOf(selectedTab)) {
                    tabs.forEach { tab ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTabName = tab.name },
                            text = { Text(stringResource(tab.titleRes), maxLines = 1, softWrap = false, fontSize = 12.sp) },
                        )
                    }
                }
            }
            when (selectedTab) {
                DetailTab.OVERVIEW -> PrinterOverviewContent(
                    profile = profile,
                    snapshot = snapshot,
                    localTimelapseControls = {
                        LocalTimelapseControls(
                            printerId = printerId,
                            state = timelapseState,
                            preferences = timelapsePreferences,
                            onPreferencesChanged = { updated ->
                                scope.launch {
                                    app.container.settingsStore.setTimelapsePreferences(printerId, updated)
                                }
                            },
                        )
                    },
                )
                DetailTab.CONTROLS -> PrinterControlsContent(
                    viewModel = viewModel,
                    snapshot = snapshot,
                    onStop = { confirmStop = true },
                    onEstop = { confirmEstop = true },
                    customTemperaturePresets = appSettings.customTemperaturePresets,
                    onCustomTemperaturePresetsChanged = { presets ->
                        scope.launch { app.container.settingsStore.setCustomTemperaturePresets(presets) }
                    },
                    macroPreferences = appSettings.macroPreferences[printerId] ?: MacroPreferences(),
                    onMacroPreferencesChanged = { preferences ->
                        scope.launch {
                            app.container.settingsStore.setMacroPreferences(
                                printerId,
                                preferences.takeUnless {
                                    it.favourites.isEmpty() && it.recent.isEmpty() && it.order.isEmpty()
                                },
                            )
                        }
                    },
                )
                DetailTab.FILES -> PrinterFilesContent(viewModel, profile, snapshot, fleetPrint)
                DetailTab.JOBS -> PrinterJobsContent(viewModel, snapshot, snackbar)
                DetailTab.MATERIALS -> PrinterMaterialsContent(viewModel, snapshot)
                DetailTab.CONSOLE -> PrinterConsoleContent(console, viewModel::sendConsole)
            }
        }
    }

    if (showWebcam) {
        WebcamViewer(webcams = cameras, temperatureOverlay = cameraOverlay, onDismiss = { showWebcam = false })
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.printer_stop_print_title)) },
            text = { Text(stringResource(R.string.printer_stop_print_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = false
                    viewModel.execute(PrinterCommand.Cancel)
                }) { Text(stringResource(R.string.printer_stop_print)) }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.printer_keep_printing)) } },
        )
    }

    if (confirmEstop) {
        AlertDialog(
            onDismissRequest = { confirmEstop = false },
            title = { Text(stringResource(R.string.printer_estop_title)) },
            text = { Text(stringResource(R.string.printer_estop_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmEstop = false
                    viewModel.execute(PrinterCommand.EmergencyStop)
                }) { Text(stringResource(R.string.printer_cmd_emergency_stop)) }
            },
            dismissButton = { TextButton(onClick = { confirmEstop = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (showSystem) {
        PrinterSystemSheet(viewModel, snapshot) { showSystem = false }
    }
}

@Composable
private fun printerDetailViewModel(printerId: String): PrinterDetailViewModel {
    val context = LocalContext.current.applicationContext
    return rememberAppViewModel(key = printerId) {
        PrinterDetailViewModel(it.repository, it.fileGateway, printerId, context.resources)
    }
}
