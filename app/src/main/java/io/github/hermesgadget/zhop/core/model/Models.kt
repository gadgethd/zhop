package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class DriverType { MOONRAKER, BAMBUDDY, BAMBU_LAN }

@Serializable
enum class CardSize { COMPACT, STANDARD }

enum class PrinterState {
    OFFLINE, IDLE, PREPARING, PRINTING, PAUSED, FINISHED, FAILED, UNKNOWN
}

enum class ConnectionStatus { CONNECTING, ONLINE, OFFLINE, AUTH_ERROR }

enum class Capability {
    PAUSE_RESUME, CANCEL, TEMPERATURES, AMS, SPEED, JOG, EXTRUDE, FANS,
    HOME, MACROS, CONSOLE, EMERGENCY_STOP, MOTORS_OFF,
    BED_MESH, QUEUE_PAUSE, CONFIG, MAINTENANCE_ACTION, HISTORY,
}

@Serializable
data class PrinterProfile(
    val id: String,
    val name: String,
    val driver: DriverType,
    val baseUrl: String,
    val accentArgb: Long? = null,
    val cardSize: CardSize = CardSize.STANDARD,
    val sortOrder: Int = 0,
    val visible: Boolean = true,
    val driverOptions: JsonObject = JsonObject(emptyMap()),
)

data class Temperature(
    val label: String,
    val current: Float,
    val target: Float,
)

data class AmsTray(
    val id: Int,
    val colorArgb: Long?,
    val material: String?,
    val remainingPercent: Int?,
    val exists: Boolean = true,
)

data class AmsUnit(
    val id: Int,
    val humidity: Int? = null,
    val temperature: Float? = null,
    val trays: List<AmsTray> = emptyList(),
)

data class PrinterMessage(
    val title: String,
    val detail: String? = null,
    val severity: Severity = Severity.INFO,
) {
    enum class Severity { INFO, WARNING, ERROR }
}

data class PrintJob(
    val filename: String,
    val displayName: String? = null,
    val progress: Float? = null,
    val layer: Int? = null,
    val totalLayers: Int? = null,
    val elapsedSeconds: Long? = null,
    val remainingSeconds: Long? = null,
    val filamentUsedMm: Float? = null,
    val filamentUsedGrams: Float? = null,
)

data class PrintFile(
    val id: String,
    val name: String,
    val path: String? = null,
    val sizeBytes: Long? = null,
    val modifiedEpochSeconds: Long? = null,
    val printTimeSeconds: Long? = null,
    val filamentGrams: Float? = null,
    val thumbnailUrl: String? = null,
)

data class PrinterFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val path: String? = null,
)

data class FilePreview(
    val url: String,
    val label: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)

data class MacroParameter(
    val name: String,
    val defaultValue: String? = null,
)

data class Macro(
    val name: String,
    val description: String? = null,
    val group: String = "Default",
    val parameters: List<MacroParameter> = emptyList(),
)

data class TemperaturePreset(
    val id: String,
    val name: String,
    val nozzle: Int,
    val bed: Int,
    val customGcode: String? = null,
)

data class OutputPin(
    val id: String,
    val label: String,
    val value: Float,
    val minValue: Float = 0f,
    val maxValue: Float = 1f,
    val pwm: Boolean = false,
)

data class WebcamConfig(
    val id: String,
    val name: String,
    val streamUrl: String? = null,
    val snapshotUrl: String? = null,
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
)

data class HistoryEntry(
    val id: String,
    val fileName: String,
    val status: String,
    val startedAtEpochSeconds: Long? = null,
    val durationSeconds: Long? = null,
    val filamentGrams: Float? = null,
    val thumbnailUrl: String? = null,
    val archiveId: String? = null,
)

data class QueueItem(
    val id: String,
    val fileName: String,
    val state: String,
    val position: Int = 0,
)

data class PowerDevice(
    val id: String,
    val label: String,
    val on: Boolean,
    val lockedWhilePrinting: Boolean = false,
    val type: String? = null,
)

data class MaintenanceItem(
    val id: String,
    val name: String,
    val detail: String? = null,
    val due: Boolean = false,
    val warning: Boolean = false,
    val wikiUrl: String? = null,
)

data class UpdateInfo(
    val component: String,
    val currentVersion: String? = null,
    val latestVersion: String? = null,
    val updateAvailable: Boolean = false,
)

data class PrintObject(
    val name: String,
    val excluded: Boolean = false,
)

data class Spool(
    val id: String,
    val name: String,
    val material: String? = null,
    val colorHex: String? = null,
    val remainingWeight: Float? = null,
    val location: String? = null,
)

data class SpoolmanStatus(
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val url: String? = null,
    val spools: List<Spool> = emptyList(),
)

data class BedMesh(
    val profileName: String? = null,
    val meshMin: List<Float> = emptyList(),
    val meshMax: List<Float> = emptyList(),
    val probedMatrix: List<List<Float>> = emptyList(),
    val meshMatrix: List<List<Float>> = emptyList(),
    val profiles: List<String> = emptyList(),
) {
    val matrix: List<List<Float>> get() = meshMatrix.ifEmpty { probedMatrix }
    val isEmpty: Boolean get() = matrix.isEmpty() || matrix.all { row -> row.isEmpty() }
}

@Serializable
data class PrinterGroup(
    val id: String,
    val name: String,
    val printerIds: Set<String> = emptySet(),
)

data class Timelapse(
    val id: String,
    val name: String,
    val mimeType: String = "video/mp4",
)

data class PrinterSnapshot(
    val printerId: String,
    val connection: ConnectionStatus = ConnectionStatus.CONNECTING,
    val state: PrinterState = PrinterState.OFFLINE,
    val rawState: String = "",
    val stateMessage: String? = null,
    val job: PrintJob? = null,
    val temperatures: List<Temperature> = emptyList(),
    val ams: List<AmsUnit> = emptyList(),
    val messages: List<PrinterMessage> = emptyList(),
    val cameraUrl: String? = null,
    val cameraStreamUrl: String? = null,
    val cameraRotation: Int = 0,
    val webcams: List<WebcamConfig> = emptyList(),
    val capabilities: Set<Capability> = emptySet(),
    val speedPercent: Int? = null,
    val fanPercent: Int? = null,
    val lightOn: Boolean? = null,
    val objects: List<PrintObject> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long? = null,
) {
    val isOnline: Boolean get() = connection == ConnectionStatus.ONLINE
    val isBusy: Boolean get() = state == PrinterState.PRINTING || state == PrinterState.PAUSED || state == PrinterState.PREPARING
}

data class StartOptions(
    val bedLevelling: Boolean = true,
    val flowCalibration: Boolean = true,
    val vibrationCalibration: Boolean = true,
    val useAms: Boolean = true,
)

sealed interface PrinterCommand {
    data object Pause : PrinterCommand
    data object Resume : PrinterCommand
    data object Cancel : PrinterCommand
    data class SetNozzleTarget(val celsius: Int) : PrinterCommand
    data class SetBedTarget(val celsius: Int) : PrinterCommand
    data class SetFanPercent(val percent: Int) : PrinterCommand
    data class SetSpeedPercent(val percent: Int) : PrinterCommand
    data object Home : PrinterCommand
    data object MotorsOff : PrinterCommand
    data class Jog(val axis: String, val millimeters: Float, val feedrate: Int = 3000) : PrinterCommand
    data class Extrude(val millimeters: Float, val feedrate: Int = 300) : PrinterCommand
    data class RunMacro(val name: String, val parameters: Map<String, String> = emptyMap()) : PrinterCommand
    data class RunGcode(val script: String) : PrinterCommand
    data class SetLight(val on: Boolean) : PrinterCommand
    data class SetPin(val id: String, val value: Float) : PrinterCommand
    data object EmergencyStop : PrinterCommand
    data class LoadAmsTray(val trayId: Int) : PrinterCommand
    data class StartFile(val file: PrintFile, val options: StartOptions = StartOptions()) : PrinterCommand
}

sealed interface CommandResult {
    data class Success(val message: String = "Command sent") : CommandResult
    data class Failure(val message: String, val kind: FailureKind = FailureKind.UNKNOWN) : CommandResult
}

enum class FailureKind { UNREACHABLE, TIMEOUT, AUTH, BAD_RESPONSE, PRINTER_REJECTED, UNSUPPORTED, UNKNOWN }

data class ProbeResult(
    val ok: Boolean,
    val name: String? = null,
    val model: String? = null,
    val firmware: String? = null,
    val message: String = "",
    val capabilities: Set<Capability> = emptySet(),
    val discoveredPrinters: List<DiscoveredPrinter> = emptyList(),
)

data class DiscoveredPrinter(
    val externalId: String,
    val name: String,
    val model: String? = null,
    val driverOptions: JsonObject = JsonObject(emptyMap()),
)
