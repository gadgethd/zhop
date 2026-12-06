package io.github.hermesgadget.zhop.driver.bambuddy


import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.Spool
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.num
import io.github.hermesgadget.zhop.driver.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class BambuddyMachineApi(private val client: BambuddyClient) {
    suspend fun powerDevices(profile: PrinterProfile, apiKey: String?): List<PowerDevice> {
        val devices = runCatching {
            client.array(client.get(profile, apiKey, "/api/v1/smart-plugs/"))
        }.getOrDefault(JsonArray(emptyList()))
        return devices.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.int("id")?.toString() ?: return@mapNotNull null
            PowerDevice(
                id = id,
                label = obj.str("name") ?: "Smart plug $id",
                on = obj.str("state") == "on" || obj.str("status") == "on",
                type = obj.str("plug_type"),
            )
        }
    }

    suspend fun setPower(
        profile: PrinterProfile,
        apiKey: String?,
        deviceId: String,
        on: Boolean,
    ): CommandResult = runCatching {
        client.post(
            profile,
            apiKey,
            "/api/v1/smart-plugs/$deviceId/control",
            body = kotlinx.serialization.json.buildJsonObject {
                put("action", if (on) "on" else "off")
            },
        )
        CommandResult.Success(if (on) "Powered on" else "Powered off")
    }.getOrElse { CommandResult.Failure(it.message ?: "Power action failed") }

    suspend fun maintenance(profile: PrinterProfile, apiKey: String?): List<MaintenanceItem> {
        val printerId = profile.printerId() ?: return emptyList()
        val overview = runCatching {
            client.array(client.get(profile, apiKey, "/api/v1/maintenance/overview"))
        }.getOrDefault(JsonArray(emptyList()))
        val printer = overview.firstOrNull { (it as? JsonObject)?.int("printer_id") == printerId } as? JsonObject
            ?: return emptyList()
        val items = printer["maintenance_items"]?.jsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            if (obj.str("enabled") == "false") return@mapNotNull null
            val id = obj.int("id")?.toString() ?: return@mapNotNull null
            val since = obj.num("hours_since_maintenance")
            val interval = obj.num("interval_hours")
            MaintenanceItem(
                id = id,
                name = obj.str("maintenance_type_name") ?: "Maintenance",
                detail = if (since != null && interval != null) {
                    "%.1f / %.1f h".format(since, interval)
                } else null,
                due = obj.str("is_due") == "true",
                warning = obj.str("is_warning") == "true",
                wikiUrl = obj.str("maintenance_type_wiki_url"),
            )
        }
    }

    suspend fun spoolman(profile: PrinterProfile, apiKey: String?): SpoolmanStatus {
        val status = runCatching {
            client.get(profile, apiKey, "/api/v1/spoolman/status").jsonObject
        }.getOrNull() ?: return SpoolmanStatus()
        val enabled = status["enabled"]?.jsonPrimitive?.booleanOrNull ?: false
        val connected = status["connected"]?.jsonPrimitive?.booleanOrNull ?: false
        val url = status["url"]?.jsonPrimitive?.contentOrNull
        if (!enabled || !connected) return SpoolmanStatus(enabled, connected, url)
        val response = runCatching {
            client.get(profile, apiKey, "/api/v1/spoolman/spools")
        }.getOrNull() ?: return SpoolmanStatus(enabled, connected, url)
        val array = when (response) {
            is JsonArray -> response
            is JsonObject -> (response["spools"] ?: response["data"])?.jsonArray
            else -> null
        } ?: JsonArray(emptyList())
        val spools = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val filament = obj["filament"] as? JsonObject
            Spool(
                id = obj.str("id") ?: return@mapNotNull null,
                name = filament?.str("name") ?: filament?.str("material") ?: "Spool ${obj.str("id")}",
                material = filament?.str("material"),
                colorHex = filament?.str("color_hex"),
                remainingWeight = obj.num("remaining_weight")?.toFloat(),
                location = obj.str("location"),
            )
        }
        return SpoolmanStatus(enabled, connected, url, spools)
    }

    suspend fun performMaintenance(profile: PrinterProfile, apiKey: String?, itemId: String): CommandResult =
        runCatching {
            client.post(profile, apiKey, "/api/v1/maintenance/items/$itemId/perform")
            CommandResult.Success("Maintenance marked done")
        }.getOrElse { CommandResult.Failure(it.message ?: "Maintenance action failed") }

    suspend fun updates(profile: PrinterProfile, apiKey: String?): List<UpdateInfo> {
        val printerId = profile.printerId() ?: return emptyList()
        val response = runCatching {
            client.get(profile, apiKey, "/api/v1/firmware/updates")
        }.getOrNull() ?: return emptyList()
        val updates = response.jsonObject["updates"]?.jsonArray ?: return emptyList()
        return updates.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            if (obj.int("printer_id") != printerId) return@mapNotNull null
            UpdateInfo(
                component = "Firmware",
                currentVersion = obj.str("current_version"),
                latestVersion = obj.str("latest_version"),
                updateAvailable = obj.str("update_available") == "true",
            )
        }
    }

    suspend fun history(profile: PrinterProfile, apiKey: String?, limit: Int): List<HistoryEntry> {
        val response = runCatching {
            client.get(profile, apiKey, "/api/v1/print-log/", mapOf("limit" to limit.toString()))
        }.getOrNull() ?: return emptyList()
        val items = response.jsonObject["items"]?.jsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            HistoryEntry(
                id = obj.int("id")?.toString() ?: return@mapNotNull null,
                fileName = obj.str("print_name") ?: "Unknown",
                status = obj.str("status") ?: "unknown",
                startedAtEpochSeconds = obj.str("started_at")?.let {
                    runCatching { java.time.Instant.parse(if (it.endsWith("Z")) it else "${it}Z").epochSecond }.getOrNull()
                },
                durationSeconds = obj.int("duration_seconds")?.toLong(),
                filamentGrams = obj.num("filament_used_grams")?.toFloat(),
                archiveId = obj.int("archive_id")?.toString(),
            )
        }
    }

    suspend fun reprintHistory(profile: PrinterProfile, apiKey: String?, entry: HistoryEntry): CommandResult {
        val archiveId = entry.archiveId ?: return CommandResult.Failure("This print has no archive to reprint")
        return runCatching {
            client.post(profile, apiKey, "/api/v1/archives/$archiveId/reprint")
            CommandResult.Success("Started ${entry.fileName}")
        }.getOrElse { CommandResult.Failure(it.message ?: "Reprint failed") }
    }

    suspend fun queue(profile: PrinterProfile, apiKey: String?): List<QueueItem> {
        val items = runCatching { client.array(client.get(profile, apiKey, "/api/v1/queue/")) }
            .getOrDefault(JsonArray(emptyList()))
        return items.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val name = obj.str("archive_name")
                ?: obj.str("library_file_name")
                ?: return@mapIndexedNotNull null
            val status = obj.str("status") ?: "queued"
            if (status.lowercase() in setOf("completed", "failed", "cancelled", "canceled", "skipped")) {
                return@mapIndexedNotNull null
            }
            QueueItem(
                id = obj.int("id")?.toString() ?: return@mapIndexedNotNull null,
                fileName = name,
                state = status,
                position = obj.int("position") ?: index,
            )
        }.sortedBy { it.position }
    }

    suspend fun queueStart(profile: PrinterProfile, apiKey: String?): CommandResult {
        val printerId = profile.printerId() ?: return CommandResult.Failure("No Bambuddy printer selected")
        return runCatching {
            client.post(profile, apiKey, "/api/v1/queue/printer/$printerId/resume")
            CommandResult.Success("Queue started")
        }.getOrElse { CommandResult.Failure(it.message ?: "Queue start failed") }
    }

    suspend fun moveQueueItem(
        profile: PrinterProfile,
        apiKey: String?,
        item: QueueItem,
        newPosition: Int,
        items: List<QueueItem>,
    ): CommandResult = runCatching {
        val ordered = items.sortedBy { it.position }.filter { it.id != item.id }.toMutableList()
        ordered.add(newPosition.coerceIn(0, ordered.size), item)
        client.post(
            profile,
            apiKey,
            "/api/v1/queue/reorder",
            body = kotlinx.serialization.json.buildJsonObject {
                put("items", kotlinx.serialization.json.buildJsonArray {
                    ordered.forEachIndexed { index, queued ->
                        add(kotlinx.serialization.json.buildJsonObject {
                            put("id", queued.id.toIntOrNull() ?: 0)
                            put("position", index)
                        })
                    }
                })
            },
        )
        CommandResult.Success("Queue reordered")
    }.getOrElse { CommandResult.Failure(it.message ?: "Queue reorder failed") }

    suspend fun cancelQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem): CommandResult =
        runCatching {
            client.post(profile, apiKey, "/api/v1/queue/${item.id}/cancel")
            CommandResult.Success("Removed ${item.fileName} from the queue")
        }.getOrElse { CommandResult.Failure(it.message ?: "Queue action failed") }

}
