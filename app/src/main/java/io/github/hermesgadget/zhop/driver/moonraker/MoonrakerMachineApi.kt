package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MacroParameter
import io.github.hermesgadget.zhop.core.model.Spool
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.OutputPin
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class MoonrakerMachineApi(private val client: MoonrakerClient) {
    suspend fun powerDevices(profile: PrinterProfile, apiKey: String?): List<PowerDevice> {
        val response = runCatching {
            client.get(profile, apiKey, "/machine/device_power/devices")
        }.getOrNull() ?: return emptyList()
        val devices = response.jsonObject["result"]?.jsonObject?.get("devices")?.jsonArray ?: return emptyList()
        return devices.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj["device"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            PowerDevice(
                id = id,
                label = id.replace('_', ' '),
                on = obj["status"]?.jsonPrimitive?.contentOrNull == "on",
                lockedWhilePrinting = obj["locked_while_printing"]?.jsonPrimitive?.booleanOrNull == true,
                type = obj["type"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    suspend fun setPower(
        profile: PrinterProfile,
        apiKey: String?,
        deviceId: String,
        on: Boolean,
    ): CommandResult = runCatching {
        client.postJson(
            profile,
            apiKey,
            "/machine/device_power/device",
            buildJsonObject {
                put("device", deviceId)
                put("action", if (on) "on" else "off")
            },
        )
        CommandResult.Success(if (on) "Powered on" else "Powered off")
    }.getOrElse { CommandResult.Failure(it.message ?: "Power action failed") }

    suspend fun updates(profile: PrinterProfile, apiKey: String?): List<UpdateInfo> {
        val response = runCatching {
            client.get(profile, apiKey, "/machine/update/status")
        }.getOrNull() ?: return emptyList()
        val versionInfo = response.jsonObject["result"]?.jsonObject?.get("version_info")?.jsonObject ?: return emptyList()
        return versionInfo.mapNotNull { (component, element) ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val current = obj["version"]?.jsonPrimitive?.contentOrNull
            val remote = obj["remote_version"]?.jsonPrimitive?.contentOrNull
            if (current == null && remote == null) return@mapNotNull null
            UpdateInfo(
                component = obj["component_name"]?.jsonPrimitive?.contentOrNull ?: component,
                currentVersion = current,
                latestVersion = remote,
                updateAvailable = remote != null && current != null && remote != current,
            )
        }.sortedBy { it.component.lowercase() }
    }

    suspend fun history(profile: PrinterProfile, apiKey: String?, limit: Int): List<HistoryEntry> {
        val response = runCatching {
            client.get(profile, apiKey, "/server/history/list", mapOf("limit" to limit.toString()))
        }.getOrNull() ?: return emptyList()
        val jobs = response.jsonObject["result"]?.jsonObject?.get("jobs")?.jsonArray ?: return emptyList()
        return jobs.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val file = obj["filename"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val duration = obj["print_duration"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                ?: obj["total_duration"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            val filamentMm = obj["filament_used"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            HistoryEntry(
                id = obj["job_id"]?.jsonPrimitive?.contentOrNull ?: file,
                fileName = file,
                status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                startedAtEpochSeconds = obj["start_time"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong(),
                durationSeconds = duration?.toLong(),
                filamentGrams = filamentMm?.let { (it / 1000.0 * 2.98).toFloat() },
            )
        }
    }

    suspend fun reprintHistory(profile: PrinterProfile, apiKey: String?, entry: HistoryEntry): CommandResult =
        runCatching {
            client.post(profile, apiKey, "/printer/print/start", mapOf("filename" to entry.fileName))
            CommandResult.Success("Started ${entry.fileName}")
        }.getOrElse { CommandResult.Failure(it.message ?: "Reprint failed") }

    suspend fun queue(profile: PrinterProfile, apiKey: String?): List<QueueItem> {
        val response = runCatching {
            client.get(profile, apiKey, "/server/job_queue/status")
        }.getOrNull() ?: return emptyList()
        val jobs = response.jsonObject["result"]?.jsonObject?.get("queued_jobs")?.jsonArray ?: return emptyList()
        return jobs.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val file = obj["filename"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
            QueueItem(
                id = obj["job_id"]?.jsonPrimitive?.contentOrNull ?: file,
                fileName = file,
                state = obj["status"]?.jsonPrimitive?.contentOrNull ?: "queued",
                position = obj["position"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: index,
            )
        }.sortedBy { it.position }
    }

    suspend fun queueStart(profile: PrinterProfile, apiKey: String?): CommandResult =
        runCatching {
            client.post(profile, apiKey, "/server/job_queue/start")
            CommandResult.Success("Queue started")
        }.getOrElse { CommandResult.Failure(it.message ?: "Queue start failed") }

    suspend fun queuePause(profile: PrinterProfile, apiKey: String?): CommandResult =
        runCatching {
            client.post(profile, apiKey, "/server/job_queue/pause")
            CommandResult.Success("Queue paused")
        }.getOrElse { CommandResult.Failure(it.message ?: "Queue pause failed") }

    suspend fun moveQueueItem(
        profile: PrinterProfile,
        apiKey: String?,
        item: QueueItem,
        newPosition: Int,
        items: List<QueueItem>,
    ): CommandResult = runCatching {
        client.post(
            profile,
            apiKey,
            "/server/job_queue/${item.id}/move",
            mapOf("position" to newPosition.toString()),
        )
        CommandResult.Success("Queue reordered")
    }.getOrElse { CommandResult.Failure(it.message ?: "Queue reorder failed") }

    suspend fun cancelQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem): CommandResult =
        runCatching {
            client.delete(profile, apiKey, "/server/job_queue/${item.id}")
            CommandResult.Success("Removed ${item.fileName} from the queue")
        }.getOrElse { CommandResult.Failure(it.message ?: "Queue action failed") }

    suspend fun macros(profile: PrinterProfile, apiKey: String?): List<Macro> {
        val response = runCatching {
            client.get(profile, apiKey, "/printer/objects/query", mapOf("configfile" to "config"))
        }.getOrNull() ?: return emptyList()
        val config = response.jsonObject["result"]?.jsonObject
            ?.get("status")?.jsonObject
            ?.get("configfile")?.jsonObject
            ?.get("config")?.jsonObject
            ?: return emptyList()
        val parameterPattern = Regex("""params\.([A-Za-z_][A-Za-z0-9_]*)(?:\|default\(([^)]*)\))?""")
        return config.entries
            .filter { it.key.startsWith("gcode_macro ") }
            .map { (key, value) ->
                val section = value as? JsonObject ?: JsonObject(emptyMap())
                val name = key.removePrefix("gcode_macro ").trim()
                val gcode = section["gcode"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val parameters = parameterPattern.findAll(gcode)
                    .map { MacroParameter(it.groupValues[1], it.groupValues.getOrNull(2)?.takeIf { v -> v.isNotBlank() }) }
                    .distinctBy { it.name }
                    .toList()
                Macro(
                    name = name,
                    description = section["description"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    parameters = parameters,
                )
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    suspend fun configuration(profile: PrinterProfile, apiKey: String?): String? {
        val response = runCatching {
            client.get(profile, apiKey, "/printer/objects/query", mapOf("configfile" to "config"))
        }.getOrNull() ?: return null
        val config = response.jsonObject["result"]?.jsonObject
            ?.get("status")?.jsonObject
            ?.get("configfile")?.jsonObject
            ?.get("config")?.jsonObject
            ?: return null
        return buildString {
            config.entries
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
                .forEach { (section, value) ->
                    appendLine("[$section]")
                    (value as? JsonObject)?.entries
                        ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
                        ?.forEach { (key, setting) ->
                            appendLine("$key = ${setting.jsonPrimitive.contentOrNull ?: setting.toString()}")
                        }
                    appendLine()
                }
        }.trim()
    }

    suspend fun bedMesh(profile: PrinterProfile, apiKey: String?): BedMesh? {
        val response = runCatching {
            client.get(
                profile,
                apiKey,
                "/printer/objects/query",
                mapOf("bed_mesh" to "profile_name,mesh_min,mesh_max,probed_matrix,mesh_matrix,profiles"),
            )
        }.getOrNull() ?: return null
        val mesh = response.jsonObject["result"]?.jsonObject
            ?.get("status")?.jsonObject
            ?.get("bed_mesh")?.jsonObject
            ?: return null
        fun matrix(value: kotlinx.serialization.json.JsonElement?): List<List<Float>> =
            (value as? JsonArray)?.mapNotNull { row ->
                (row as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull?.toFloat() }
            } ?: emptyList()
        fun numbers(value: kotlinx.serialization.json.JsonElement?): List<Float> =
            (value as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull?.toFloat() } ?: emptyList()
        return BedMesh(
            profileName = mesh["profile_name"]?.jsonPrimitive?.contentOrNull,
            meshMin = numbers(mesh["mesh_min"]),
            meshMax = numbers(mesh["mesh_max"]),
            probedMatrix = matrix(mesh["probed_matrix"]),
            meshMatrix = matrix(mesh["mesh_matrix"]),
            profiles = (mesh["profiles"] as? JsonObject)?.keys?.sorted().orEmpty(),
        )
    }

    suspend fun spoolman(profile: PrinterProfile, apiKey: String?): SpoolmanStatus {
        val statusResponse = runCatching {
            client.get(profile, apiKey, "/server/spoolman/status")
        }.getOrNull() ?: return SpoolmanStatus()
        val status = statusResponse.jsonObject["result"]?.jsonObject ?: return SpoolmanStatus()
        val connected = status["spoolman_connected"]?.jsonPrimitive?.booleanOrNull ?: false
        val url = status["spoolman_url"]?.jsonPrimitive?.contentOrNull
        if (!connected) return SpoolmanStatus(enabled = true, connected = false, url = url)
        val spoolsResponse = runCatching {
            client.get(profile, apiKey, "/server/spoolman/spools")
        }.getOrNull()
        val spoolArray = when (val result = spoolsResponse?.jsonObject?.get("result")) {
            is JsonArray -> result
            is JsonObject -> result["spools"]?.jsonArray
            else -> null
        } ?: JsonArray(emptyList())
        val spools = spoolArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val filament = obj["filament"] as? JsonObject
            Spool(
                id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                name = filament?.get("name")?.jsonPrimitive?.contentOrNull
                    ?: filament?.get("material")?.jsonPrimitive?.contentOrNull
                    ?: "Spool ${obj["id"]?.jsonPrimitive?.contentOrNull}",
                material = filament?.get("material")?.jsonPrimitive?.contentOrNull,
                colorHex = filament?.get("color_hex")?.jsonPrimitive?.contentOrNull,
                remainingWeight = obj["remaining_weight"]?.jsonPrimitive?.doubleOrNull?.toFloat(),
                location = obj["location"]?.jsonPrimitive?.contentOrNull,
            )
        }
        return SpoolmanStatus(enabled = true, connected = true, url = url, spools = spools)
    }

    suspend fun pins(profile: PrinterProfile, apiKey: String?): List<OutputPin> {
        val objects = runCatching {
            client.objects(client.get(profile, apiKey, "/printer/objects/list"))
        }.getOrDefault(emptyList())
        val pinObjects = objects.filter { it.startsWith("output_pin ") || it.startsWith("pwm_tool ") }
        if (pinObjects.isEmpty()) return emptyList()
        val status = runCatching {
            client.objectStatus(client.get(
                profile, apiKey, "/printer/objects/query",
                pinObjects.associateWith { null },
            ))
        }.getOrNull() ?: return emptyList()
        return pinObjects.mapNotNull { objectName ->
            val obj = status[objectName] as? JsonObject ?: return@mapNotNull null
            val rawName = objectName.substringAfter(' ')
            val value = obj["value"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: return@mapNotNull null
            val pwm = objectName.startsWith("pwm_tool ")
            OutputPin(
                id = rawName,
                label = rawName.replace('_', ' '),
                value = value,
                minValue = 0f,
                maxValue = 1f,
                pwm = pwm,
            )
        }
    }

}
