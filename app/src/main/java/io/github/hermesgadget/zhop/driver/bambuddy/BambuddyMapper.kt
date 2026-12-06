package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.AmsTray
import io.github.hermesgadget.zhop.core.model.AmsUnit
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.driver.api.array
import io.github.hermesgadget.zhop.driver.api.bool
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.num
import io.github.hermesgadget.zhop.driver.api.obj
import io.github.hermesgadget.zhop.driver.api.str
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

object BambuddyMapper {
    val capabilities: Set<Capability> = setOf(
        Capability.PAUSE_RESUME, Capability.CANCEL, Capability.TEMPERATURES,
        Capability.AMS, Capability.SPEED, Capability.JOG, Capability.FANS,
        Capability.HOME, Capability.MAINTENANCE_ACTION, Capability.HISTORY,
    )

    fun map(
        profile: PrinterProfile,
        status: JsonObject,
        cameraUrl: String?,
        cameraStreamUrl: String? = null,
        connection: ConnectionStatus = ConnectionStatus.ONLINE,
    ): PrinterSnapshot {
        val connected = status.bool("connected") ?: true
        val rawState = status.str("state").orEmpty()
        val state = when {
            !connected -> PrinterState.OFFLINE
            rawState == "IDLE" -> PrinterState.IDLE
            rawState == "PREPARE" -> PrinterState.PREPARING
            rawState == "RUNNING" -> PrinterState.PRINTING
            rawState == "PAUSED" -> PrinterState.PAUSED
            rawState == "FINISH" -> PrinterState.FINISHED
            rawState == "FAILED" -> PrinterState.FAILED
            rawState.startsWith("FILAMENT_") -> PrinterState.PREPARING
            else -> PrinterState.UNKNOWN
        }

        val tempObj = status.obj("temperatures")
        val temps = buildList {
            tempObj?.let {
                add(Temperature("Nozzle", it.num("nozzle")?.roundToInt()?.toFloat() ?: 0f, it.num("nozzle_target")?.roundToInt()?.toFloat() ?: 0f))
                add(Temperature("Bed", it.num("bed")?.roundToInt()?.toFloat() ?: 0f, it.num("bed_target")?.roundToInt()?.toFloat() ?: 0f))
                it.num("chamber")?.let { chamber -> add(Temperature("Chamber", chamber.roundToInt().toFloat(), 0f)) }
            }
        }

        val progress = status.num("progress")?.toFloat()?.let { (it / 100f).coerceIn(0f, 1f) }
            ?.let { (it * 100).roundToInt() / 100f }
        val filename = status.str("current_print").orEmpty()
            .ifBlank { status.str("subtask_name").orEmpty() }
            .ifBlank { status.str("gcode_file").orEmpty() }
        val remainingMinutes = status.num("remaining_time")
        val job = if (filename.isNotBlank()) {
            PrintJob(
                filename = filename,
                displayName = status.str("subtask_name")?.takeIf { it.isNotBlank() } ?: filename.substringAfterLast('/'),
                progress = progress,
                layer = status.int("layer_num"),
                totalLayers = status.int("total_layers"),
                remainingSeconds = remainingMinutes?.let { (it * 60).toLong() },
            )
        } else null

        val messages = status.array("hms_errors").mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val code = obj.str("full_code") ?: obj.str("code") ?: "HMS"
            PrinterMessage(
                title = "HMS $code",
                detail = obj.str("module")?.let { "Module $it" },
                severity = when (obj.str("severity")?.lowercase()) {
                    "error", "fatal" -> PrinterMessage.Severity.ERROR
                    "warning", "warn" -> PrinterMessage.Severity.WARNING
                    else -> PrinterMessage.Severity.INFO
                },
            )
        }

        return PrinterSnapshot(
            printerId = profile.id,
            connection = if (connected) connection else ConnectionStatus.OFFLINE,
            state = state,
            rawState = rawState,
            job = job,
            temperatures = temps,
            ams = mapAms(status),
            messages = messages,
            cameraUrl = if (connected) cameraUrl else null,
            cameraStreamUrl = if (connected) cameraStreamUrl else null,
            webcams = if (connected) {
                listOfNotNull(
                    (cameraUrl ?: cameraStreamUrl)?.let {
                        WebcamConfig(
                            id = "default",
                            name = "Camera",
                            streamUrl = cameraStreamUrl,
                            snapshotUrl = cameraUrl,
                        )
                    },
                )
            } else {
                emptyList()
            },
            capabilities = capabilities,
            speedPercent = BambuddySpeed.percentFor(status.int("speed_level")),
            fanPercent = status.int("cooling_fan_speed")?.coerceIn(0, 100),
            lightOn = status.bool("chamber_light"),
            updatedAt = System.currentTimeMillis(),
            lastSeenAt = System.currentTimeMillis(),
        )
    }

    private fun mapAms(status: JsonObject): List<AmsUnit> {
        val units = mutableListOf<AmsUnit>()
        status.array("ams").forEachIndexed { index, element ->
            val unit = element as? JsonObject ?: return@forEachIndexed
            val trays = unit.array("tray").mapNotNull { trayElement ->
                val tray = trayElement as? JsonObject ?: return@mapNotNull null
                val exists = tray.bool("exists") ?: true
                if (!exists) return@mapNotNull null
                AmsTray(
                    id = tray.int("id") ?: 0,
                    colorArgb = parseColor(tray.str("tray_color")),
                    material = tray.str("tray_type")?.takeIf { it.isNotBlank() },
                    remainingPercent = tray.int("remain")?.takeIf { it in 0..100 },
                )
            }
            units += AmsUnit(
                id = unit.int("id") ?: index,
                humidity = unit.int("humidity"),
                temperature = unit.num("temp")?.toFloat()?.takeIf { it > 0f },
                trays = trays,
            )
        }
        val external = status.obj("vt_tray")
        if (external != null) {
            val material = external.str("tray_type")?.takeIf { it.isNotBlank() }
            if (material != null) {
                units += AmsUnit(
                    id = -1,
                    trays = listOf(
                        AmsTray(
                            id = 0,
                            colorArgb = parseColor(external.str("tray_color")),
                            material = material,
                            remainingPercent = external.int("remain")?.takeIf { it in 0..100 },
                        ),
                    ),
                )
            }
        }
        return units
    }

    private fun parseColor(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val hex = raw.removePrefix("#")
        return when (hex.length) {
            8 -> hex.take(6).toLongOrNull(16)?.or(0xFF000000)
            6 -> hex.toLongOrNull(16)?.or(0xFF000000)
            else -> null
        }
    }

}
