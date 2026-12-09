package io.github.hermesgadget.zhop.driver.bambu

import io.github.hermesgadget.zhop.core.model.AmsTray
import io.github.hermesgadget.zhop.core.model.AmsUnit
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
import io.github.hermesgadget.zhop.driver.api.array
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.num
import io.github.hermesgadget.zhop.driver.api.obj
import io.github.hermesgadget.zhop.driver.api.str
import kotlinx.serialization.json.JsonObject

/**
 * Maps the `print` object from a Bambu Lab LAN MQTT report into Zhop's model.
 *
 * P1/A1 reports are incremental after the first pushall, so [merge] is used on
 * every message and [map] receives the accumulated object.
 */
internal object BambuLanMapper {
    val capabilities: Set<Capability> = setOf(
        Capability.PAUSE_RESUME,
        Capability.CANCEL,
        Capability.TEMPERATURES,
        Capability.AMS,
        Capability.SPEED,
        Capability.FANS,
        Capability.HOME,
        Capability.MOTORS_OFF,
    )

    private val speedPercents = listOf(50, 100, 124, 166)

    fun merge(base: JsonObject, update: JsonObject): JsonObject {
        val result = base.toMutableMap()
        update.forEach { (key, value) ->
            val previous = result[key]
            result[key] = if (previous is JsonObject && value is JsonObject) {
                merge(previous, value)
            } else {
                value
            }
        }
        return JsonObject(result)
    }

    fun map(
        profile: PrinterProfile,
        print: JsonObject,
        cameraUrl: String? = null,
        cameraStreamUrl: String? = null,
    ): PrinterSnapshot {
        val state = state(print.str("gcode_state"))
        val filename = print.str("gcode_file").orEmpty().takeIf { it.isNotBlank() }
            ?: print.str("subtask_name").orEmpty().takeIf { it.isNotBlank() }
        val progress = print.num("mc_percent")?.toFloat()?.let { (it / 100f).coerceIn(0f, 1f) }
        val layer = print.int("layer_num")
        val totalLayers = print.int("total_layer_num")?.takeIf { it > 0 }
        val remaining = print.num("mc_remaining_time")?.toLong()?.let { (it * 60).coerceAtLeast(0) }
        val job = if (filename != null && state != PrinterState.IDLE) {
            PrintJob(
                filename = filename,
                displayName = filename.substringAfterLast('/'),
                progress = progress,
                layer = layer,
                totalLayers = totalLayers,
                remainingSeconds = remaining,
            )
        } else null

        val temps = buildList {
            print.num("nozzle_temper")?.let {
                add(Temperature("Nozzle", it.toFloat(), print.num("nozzle_target_temper")?.toFloat() ?: 0f))
            }
            print.num("bed_temper")?.let {
                add(Temperature("Bed", it.toFloat(), print.num("bed_target_temper")?.toFloat() ?: 0f))
            }
            print.num("chamber_temper")?.takeIf { it > 10 }?.let {
                add(Temperature("Chamber", it.toFloat(), 0f))
            }
        }

        val lights = print.array("lights_report").mapNotNull { it as? JsonObject }
        val chamberLight = lights.firstOrNull {
            it.str("node") == "chamber_light" || it.str("node") == "work_light"
        }
        val lightOn = chamberLight?.str("mode")?.let { it == "on" }

        val speed = print.int("spd_lvl")?.let { speedPercents.getOrNull(it - 1) }
        val fan = print.num("cooling_fan_speed")?.toInt()?.let { raw ->
            if (raw <= 100) raw else (raw * 100 / 255).coerceIn(0, 100)
        }

        val errorCode = print.int("print_error") ?: 0
        val failReason = print.str("fail_reason")?.takeIf { it.isNotBlank() }
        val messages = buildList {
            if (state == PrinterState.FAILED || (errorCode != 0 && state != PrinterState.IDLE)) {
                add(
                    PrinterMessage(
                        title = "Print error",
                        detail = failReason ?: "Bambu error 0x${errorCode.toString(16)}",
                        severity = PrinterMessage.Severity.ERROR,
                    ),
                )
            }
            print.array("hms").mapNotNull { it as? JsonObject }.forEach { hms ->
                val code = hms.str("code") ?: hms.str("hms_id") ?: hms.str("full_code") ?: "HMS"
                add(
                    PrinterMessage(
                        title = "HMS $code",
                        detail = hms.str("message") ?: hms.str("module"),
                        severity = PrinterMessage.Severity.ERROR,
                    ),
                )
            }
        }

        return PrinterSnapshot(
            printerId = profile.id,
            connection = io.github.hermesgadget.zhop.core.model.ConnectionStatus.ONLINE,
            state = state,
            rawState = print.str("gcode_state").orEmpty(),
            stateMessage = when {
                state == PrinterState.FAILED -> failReason ?: "Print failed"
                errorCode != 0 && state != PrinterState.IDLE -> "Print error 0x${errorCode.toString(16)}"
                else -> null
            },
            job = job,
            temperatures = temps,
            ams = ams(print),
            messages = messages,
            capabilities = capabilities,
            speedPercent = speed,
            fanPercent = fan,
            lightOn = lightOn,
            cameraUrl = cameraUrl,
            cameraStreamUrl = cameraStreamUrl,
            webcams = if (cameraUrl != null) {
                listOf(
                    io.github.hermesgadget.zhop.core.model.WebcamConfig(
                        id = "${profile.id}-chamber",
                        name = "Chamber camera",
                        streamUrl = cameraStreamUrl,
                        snapshotUrl = cameraUrl,
                    ),
                )
            } else {
                emptyList()
            },
            updatedAt = System.currentTimeMillis(),
            lastSeenAt = System.currentTimeMillis(),
        )
    }

    private fun state(raw: String?): PrinterState = when (raw?.uppercase()) {
        "IDLE" -> PrinterState.IDLE
        "PREPARE", "SLICING", "PREPARING" -> PrinterState.PREPARING
        "RUNNING" -> PrinterState.PRINTING
        "PAUSE", "PAUSED" -> PrinterState.PAUSED
        "FINISH", "FINISHED" -> PrinterState.FINISHED
        "FAILED" -> PrinterState.FAILED
        else -> PrinterState.UNKNOWN
    }

    private fun ams(print: JsonObject): List<AmsUnit> {
        val units = print.obj("ams")?.array("ams") ?: return emptyList()
        return units.mapNotNull { element ->
            val unit = element as? JsonObject ?: return@mapNotNull null
            val id = unit.str("id")?.toIntOrNull() ?: return@mapNotNull null
            val trays = unit.array("tray").mapNotNull { trayElement ->
                val tray = trayElement as? JsonObject ?: return@mapNotNull null
                val trayId = tray.str("id")?.toIntOrNull() ?: return@mapNotNull null
                val type = tray.str("tray_type")?.takeIf { it.isNotBlank() }
                AmsTray(
                    id = trayId,
                    colorArgb = colorArgb(tray.str("tray_color")),
                    material = type,
                    remainingPercent = tray.str("remain")?.toIntOrNull()?.takeIf { it in 0..100 },
                    exists = type != null,
                )
            }
            AmsUnit(
                id = id,
                humidity = unit.str("humidity")?.toIntOrNull(),
                temperature = unit.str("temp")?.toFloatOrNull(),
                trays = trays,
            )
        }
    }

    /** Bambu sends RGBA (`FFFFFFFF`) while Compose wants packed ARGB. */
    private fun colorArgb(raw: String?): Long? {
        val value = raw?.trim()?.removePrefix("#")?.takeIf { it.length == 8 || it.length == 6 } ?: return null
        val rgb = value.take(6).toLongOrNull(16) ?: return null
        return 0xFF000000L or rgb
    }
}
