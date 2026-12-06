package io.github.hermesgadget.zhop.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.hermesgadget.zhop.widget.WidgetState
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.data.ThemeMode
import io.github.hermesgadget.zhop.service.PrinterMonitorService
import io.github.hermesgadget.zhop.ui.addprinter.AddPrinterScreen
import io.github.hermesgadget.zhop.ui.fleet.FleetScreen
import io.github.hermesgadget.zhop.ui.printer.PrinterDetailScreen
import io.github.hermesgadget.zhop.ui.settings.SettingsScreen
import io.github.hermesgadget.zhop.ui.theme.ZhopTheme
import kotlinx.coroutines.flow.combine

@Composable
fun ZhopRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ZhopApplication
    val settings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    LaunchedEffect(Unit) {
        combine(
            app.container.repository.profiles,
            app.container.repository.snapshots,
        ) { profiles, snapshots -> WidgetState.from(profiles, snapshots) }
            .collect { app.container.widgetPublisher.publish(it) }
    }

    LaunchedEffect(settings.monitoringEnabled) {
        if (settings.monitoringEnabled) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PrinterMonitorService::class.java),
            )
        } else {
            context.stopService(Intent(context, PrinterMonitorService::class.java))
        }
    }

    if (Build.VERSION.SDK_INT >= 37) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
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
        ZhopApp(keepScreenAwake = settings.keepScreenAwake)
    }
}

@Composable
fun ZhopApp(keepScreenAwake: Boolean = false) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "fleet") {
        composable("fleet") {
            FleetScreen(
                onAddPrinter = { navController.navigate("add") },
                onOpenPrinter = { id -> navController.navigate("printer/$id") },
                onSettings = { navController.navigate("settings") },
            )
        }
        composable(
            route = "printer/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            PrinterDetailScreen(
                printerId = id,
                keepScreenAwake = keepScreenAwake,
                onBack = { navController.popBackStack() },
            )
        }
        composable("add") {
            AddPrinterScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
