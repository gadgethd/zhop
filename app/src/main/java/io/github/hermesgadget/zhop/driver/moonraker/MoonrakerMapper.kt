package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.driver.api.num
import io.github.hermesgadget.zhop.driver.api.obj
import io.github.hermesgadget.zhop.driver.api.str
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrintObject
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.Temperature
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.roundToInt
import kotlinx.serialization.json.jsonArray

object MoonrakerMapper {
    val capabilities: Set<Capability> = setOf(
        Capability.PAUSE_RESUME, Capability.CANCEL, Capability.TEMPERATURES,
        Capability.MACROS, Capability.CONSOLE, Capability.JOG, Capability.EXTRUDE,
        Capability.FANS, Capability.HOME, Capability.EMERGENCY_STOP, Capability.SPEED,
        Capability.MOTORS_OFF,
        Capability.BED_MESH, Capability.QUEUE_PAUSE, Capability.CONFIG, Capability.HISTORY,
    )

    fun map(
        profile: PrinterProfile,
        status: JsonObject,
        cameraUrl: String?,
        cameraStreamUrl: String? = null,
        cameraRotation: Int = 0,
        webcams: List<WebcamConfig> = emptyList(),
        connection: ConnectionStatus = ConnectionStatus.ONLINE,
    ): PrinterSnapshot {
        val printStats = status.obj("print_stats")
        val virtualSd = status.obj("virtual_sdcard")
        val webhooks = status.obj("webhooks")
        val displayStatus = status.obj("display_status")
        val extruder = status.obj("extruder")
        val bed = status.obj("heater_bed")
        val toolhead = status.obj("toolhead")
        val fan = status.obj("fan")
        val gcodeMove = status.obj("gcode_move")
        val excludeObject = status.obj("exclude_object")
        val excludedNames = excludeObject?.get("excluded_objects")?.jsonArray
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.toSet()
            .orEmpty()
        val printObjects = excludeObject?.get("objects")?.jsonArray?.mapNotNull { element ->
            val name = when (element) {
                is JsonPrimitive -> element.contentOrNull
                is JsonObject -> element.str("name")
                else -> null
            } ?: return@mapNotNull null
            PrintObject(name = name, excluded = name in excludedNames)
        }.orEmpty()

        val rawState = printStats?.str("state") ?: ""
        val state = when (rawState) {
            "standby" -> PrinterState.IDLE
            "printing" -> PrinterState.PRINTING
            "paused" -> PrinterState.PAUSED
            "complete" -> PrinterState.FINISHED
            "error" -> PrinterState.FAILED
            "cancelled" -> PrinterState.IDLE
            else -> when (webhooks?.str("state")) {
                "ready" -> PrinterState.IDLE
                "error", "shutdown" -> PrinterState.FAILED
                else -> PrinterState.UNKNOWN
            }
        }

        val progress = virtualSd?.num("progress")?.toFloat()?.coerceIn(0f, 1f)
            ?.let { (it * 100).roundToInt() / 100f }
        val filename = printStats?.str("filename").orEmpty()
        val job = if (filename.isNotBlank()) {
            PrintJob(
                filename = filename,
                displayName = filename.substringAfterLast('/'),
                progress = progress,
                elapsedSeconds = printStats?.num("print_duration")?.toLong(),
                remainingSeconds = null,
                filamentUsedMm = printStats?.num("filament_used")?.toFloat()
                    ?.let { (it / 100).roundToInt() * 100f },
            )
        } else null

        val temps = buildList {
            extruder?.let {
                add(Temperature("Nozzle", it.num("temperature")?.roundToInt()?.toFloat() ?: 0f, it.num("target")?.roundToInt()?.toFloat() ?: 0f))
            }
            bed?.let {
                add(Temperature("Bed", it.num("temperature")?.roundToInt()?.toFloat() ?: 0f, it.num("target")?.roundToInt()?.toFloat() ?: 0f))
            }
            status.entries.filter { it.key.startsWith("temperature_sensor ") }.forEach { (key, value) ->
                val obj = value as? JsonObject ?: return@forEach
                val label = key.removePrefix("temperature_sensor ").replace('_', ' ').replaceFirstChar { it.uppercase() }
                add(Temperature(label, obj.num("temperature")?.roundToInt()?.toFloat() ?: 0f, 0f))
            }
        }

        val messages = buildList {
            printStats?.str("message")?.takeIf { it.isNotBlank() }?.let {
                // print_stats.message is progress/status text ("Layer 32",
                // "Heating nozzle"), not a warning. Errors are emitted below
                // from the error state and from webhooks.
                add(PrinterMessage("Printer message", it, PrinterMessage.Severity.INFO))
            }
            if (rawState == "error") {
                add(PrinterMessage("Print error", printStats?.str("message"), PrinterMessage.Severity.ERROR))
            }
            if (webhooks?.str("state") in setOf("error", "shutdown")) {
                add(PrinterMessage("Klipper ${webhooks?.str("state")}", webhooks?.str("state_message"), PrinterMessage.Severity.ERROR))
            }
        }

        return PrinterSnapshot(
            printerId = profile.id,
            connection = connection,
            state = state,
            rawState = rawState,
            stateMessage = webhooks?.str("state_message")?.takeIf { it.isNotBlank() }
                ?: displayStatus?.str("message")?.takeIf { it.isNotBlank() },
            job = job,
            temperatures = temps,
            messages = messages,
            cameraUrl = cameraUrl,
            cameraStreamUrl = cameraStreamUrl,
            cameraRotation = cameraRotation,
            webcams = webcams.ifEmpty {
                listOfNotNull(
                    (cameraUrl ?: cameraStreamUrl)?.let {
                        WebcamConfig(
                            id = "default",
                            name = "Camera",
                            streamUrl = cameraStreamUrl,
                            snapshotUrl = cameraUrl,
                            rotation = cameraRotation,
                        )
                    },
                )
            },
            capabilities = capabilities,
            speedPercent = gcodeMove?.num("speed_factor")?.let { (it * 100).toInt() },
            fanPercent = fan?.num("speed")?.let { (it * 100).toInt().coerceIn(0, 100) },
            objects = printObjects,
            updatedAt = System.currentTimeMillis(),
            lastSeenAt = System.currentTimeMillis(),
        )
    }

    fun merge(target: JsonObject, update: JsonObject): JsonObject {
        val result = target.toMutableMap()
        update.forEach { (key, value) ->
            val existing = result[key]
            result[key] = if (existing is JsonObject && value is JsonObject) {
                JsonObject(existing.toMutableMap().apply { putAll(value) })
            } else value
        }
        return JsonObject(result)
    }

    fun subscribeObjects(objects: List<String>): JsonObject = JsonObject(
        objects.associateWith { JsonNull },
    )

}
