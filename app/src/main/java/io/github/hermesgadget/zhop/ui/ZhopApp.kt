package io.github.hermesgadget.zhop.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.data.ThemeMode
import io.github.hermesgadget.zhop.core.ui.PaneMode
import io.github.hermesgadget.zhop.core.ui.rememberWindowLayout
import io.github.hermesgadget.zhop.service.PrinterMonitorService
import io.github.hermesgadget.zhop.ui.addprinter.AddPrinterScreen
import io.github.hermesgadget.zhop.ui.fleet.FleetDetailPane
import io.github.hermesgadget.zhop.ui.fleet.FleetScreen
import io.github.hermesgadget.zhop.ui.printer.FleetPrintDialog
import io.github.hermesgadget.zhop.ui.printer.FleetPrintOperation
import io.github.hermesgadget.zhop.ui.printer.FleetPrintState
import io.github.hermesgadget.zhop.ui.printer.PrinterDetailScreen
import io.github.hermesgadget.zhop.ui.settings.SettingsScreen
import io.github.hermesgadget.zhop.ui.theme.ZhopTheme
import io.github.hermesgadget.zhop.widget.WidgetState
import kotlinx.coroutines.flow.combine

@Composable
fun ZhopRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ZhopApplication
    val settings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val access = rememberLanAccess()

    LaunchedEffect(Unit) {
        var first = true
        combine(
            app.container.repository.profiles,
            app.container.repository.snapshots,
        ) { profiles, snapshots -> WidgetState.from(profiles, snapshots) }
            .collect {
                // The first emission after a cold start forces one redraw so a
                // reinstalled app cannot leave widgets on a previous install's data.
                app.container.widgetPublisher.publish(it, force = first)
                first = false
            }
    }

    val monitor = shouldMonitor(settings.monitoringEnabled, access.state)
    LaunchedEffect(monitor) {
        if (!monitor) context.stopService(Intent(context, PrinterMonitorService::class.java))
    }
    // Starting a foreground service requires a foreground app. Keep it running on pause.
    LifecycleResumeEffect(monitor) {
        if (monitor && hasLanPermission(context)) {
            ContextCompat.startForegroundService(context, Intent(context, PrinterMonitorService::class.java))
        }
        onPauseOrDispose { }
    }

    ZhopTheme(
        darkTheme = when (settings.themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
        },
        dynamicColor = settings.dynamicColor,
        amoled = settings.amoled,
    ) {
        ZhopApp(settings.keepScreenAwake, access)
    }
}

private class FleetPrintViewModel(repository: FleetRepository, canAccessLan: () -> Boolean) : ViewModel() {
    val operation = FleetPrintOperation(viewModelScope, canAccessLan) { source, target, file ->
        repository.startFleetPrint(source, target, file)
    }
}

@Composable
private fun ZhopApp(keepScreenAwake: Boolean, access: LanAccess) {
    val app = LocalContext.current.applicationContext
    // Above the NavHost: popping the source destination does not cancel or reset a submitted batch.
    val operation = rememberAppViewModel { FleetPrintViewModel(it.repository) { hasLanPermission(app) } }.operation
    val fleetPrint by operation.state.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val windowLayout = rememberWindowLayout()
    NavHost(navController = navController, startDestination = "fleet") {
        composable("fleet") {
            RequireLanAccess(access) {
                if (windowLayout.paneMode == PaneMode.SINGLE) {
                    FleetScreen(
                        onAddPrinter = { navController.navigate("add") },
                        onOpenPrinter = { id -> navController.navigate("printer/$id") },
                        onSettings = { navController.navigate("settings") },
                    )
                } else {
                    FleetDetailPane(
                        keepScreenAwake = keepScreenAwake,
                        fleetPrint = operation,
                        initialSelectedId = null,
                        onAddPrinter = { navController.navigate("add") },
                        onSettings = { navController.navigate("settings") },
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
        composable(
            route = "printer/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            RequireLanAccess(access) {
                val id = entry.arguments?.getString("id").orEmpty()
                if (windowLayout.paneMode == PaneMode.SINGLE) {
                    PrinterDetailScreen(
                        printerId = id,
                        keepScreenAwake = keepScreenAwake,
                        onBack = { navController.popBackStack() },
                        fleetPrint = operation,
                    )
                } else {
                    FleetDetailPane(
                        keepScreenAwake = keepScreenAwake,
                        fleetPrint = operation,
                        initialSelectedId = id,
                        onAddPrinter = { navController.navigate("add") },
                        onSettings = { navController.navigate("settings") },
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
        composable("add") {
            RequireLanAccess(access) {
                AddPrinterScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                )
            }
        }
        composable("settings") {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
    LaunchedEffect(access.state) {
        if (access.state != LanAccessState.ALLOWED) operation.invalidateChoice()
    }
    if (access.state == LanAccessState.ALLOWED || fleetPrint is FleetPrintState.Submitted) {
        FleetPrintDialog(operation, fleetPrint)
    }
}
