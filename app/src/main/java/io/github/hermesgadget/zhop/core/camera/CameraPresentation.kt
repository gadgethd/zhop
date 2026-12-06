package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import kotlin.math.roundToInt

/** The preview, fullscreen first page and recorder all resolve the same retained primary camera. */
internal fun PrinterSnapshot.cameraViews(): List<WebcamConfig> {
    val first = webcams.firstOrNull()
    val stream = cameraStreamUrl ?: first?.streamUrl
    val still = cameraUrl ?: first?.snapshotUrl
    if (stream == null && still == null) return webcams.filter { it.streamUrl != null || it.snapshotUrl != null }
    val primary = (first ?: WebcamConfig("primary", "Printer")).copy(
        streamUrl = stream,
        snapshotUrl = still,
        rotation = cameraRotation.takeIf { it != 0 } ?: first?.rotation ?: 0,
    )
    return listOf(primary) + webcams.drop(1).filter { it.streamUrl != null || it.snapshotUrl != null }
}

internal fun PrinterSnapshot.cameraTemperatureText(enabled: Boolean): String? {
    if (!enabled || !isOnline) return null
    return listOf("Nozzle", "Bed").mapNotNull { name ->
        temperatures.firstOrNull { it.label.equals(name, ignoreCase = true) && it.current.isFinite() }
            ?.let { "$name ${it.current.roundToInt()} °C" }
    }.joinToString(" · ").ifEmpty { null }
}

internal fun PrinterSnapshot.timelapseJobKey(): String? =
    if (isOnline && (state == PrinterState.PRINTING || state == PrinterState.PAUSED)) job?.filename.orEmpty() else null
