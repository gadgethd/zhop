package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.Serializable

@Serializable
data class BackupPrinter(
    val profile: PrinterProfile,
    val apiKey: String? = null,
)

@Serializable
data class BackupSettings(
    val themeMode: String = "system",
    val dynamicColor: Boolean = true,
    val amoled: Boolean = false,
    val monitoringEnabled: Boolean = false,
    val keepScreenAwake: Boolean = false,
    val notifyPrintStarted: Boolean = true,
    val notifyPrintFinished: Boolean = true,
    val notifyPrintPaused: Boolean = true,
    val notifyErrors: Boolean = true,
    val notifyStatusMessages: Boolean = false,
    val notifyProgress: Boolean = true,
    val progressNotifyStep: Int = 25,
    val notifyCameraImage: Boolean = true,
)

@Serializable
data class FleetBackup(
    val app: String = "Zhop",
    val version: Int = 1,
    val exportedAt: String = "",
    val printers: List<BackupPrinter> = emptyList(),
    val groups: List<PrinterGroup> = emptyList(),
    val settings: BackupSettings? = null,
)
