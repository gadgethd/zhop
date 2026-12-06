package io.github.hermesgadget.zhop.driver.bambuddy


import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.driver.api.int
import io.github.hermesgadget.zhop.driver.api.num
import io.github.hermesgadget.zhop.driver.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class BambuddyLibraryApi(private val client: BambuddyClient) {
    suspend fun listFiles(profile: PrinterProfile, apiKey: String?): List<PrintFile> =
        listFiles(profile, apiKey, null)

    suspend fun listFiles(
        profile: PrinterProfile,
        apiKey: String?,
        folder: PrinterFolder?,
    ): List<PrintFile> {
        val query = if (folder == null) {
            mapOf("include_root" to "true")
        } else {
            mapOf("folder_id" to folder.id, "include_root" to "false")
        }
        val files = client.array(client.get(profile, apiKey, "/api/v1/library/files/", query))
        return files.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.int("id") ?: return@mapNotNull null
            PrintFile(
                id = id.toString(),
                name = obj.str("print_name") ?: obj.str("filename") ?: "File $id",
                sizeBytes = obj.str("file_size")?.toLongOrNull(),
                modifiedEpochSeconds = null,
                printTimeSeconds = obj.int("print_time_seconds")?.toLong(),
                filamentGrams = obj.num("filament_used_grams")?.toFloat(),
                thumbnailUrl = obj.str("thumbnail_path")?.takeIf { it.isNotBlank() }?.let {
                    client.resolve(profile, "/api/v1/library/files/$id/thumbnail")
                },
            )
        }
    }

    suspend fun folders(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
    ): List<PrinterFolder> {
        val folders = runCatching {
            client.array(client.get(profile, apiKey, "/api/v1/library/folders"))
        }.getOrDefault(JsonArray(emptyList()))
        val parentId = parent?.id?.toIntOrNull()
        return folders.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.int("id") ?: return@mapNotNull null
            val objParent = obj.int("parent_id")
            if (objParent != parentId) return@mapNotNull null
            PrinterFolder(
                id = id.toString(),
                name = obj.str("name") ?: "Folder $id",
                parentId = objParent?.toString(),
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun createFolder(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
        name: String,
    ): CommandResult = runCatching {
        client.post(
            profile,
            apiKey,
            "/api/v1/library/folders/",
            body = kotlinx.serialization.json.buildJsonObject {
                put("name", name)
                parent?.id?.toIntOrNull()?.let { put("parent_id", it) }
            },
        )
        CommandResult.Success("Folder created")
    }.getOrElse { CommandResult.Failure(it.message ?: "Create folder failed") }

    suspend fun filePreviews(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): List<FilePreview> {
        val id = file.id.toIntOrNull() ?: return emptyList()
        val previews = mutableListOf<FilePreview>()
        val plates = runCatching {
            client.get(profile, apiKey, "/api/v1/library/files/$id/plates").jsonObject
        }.getOrNull()
        val plateArray = plates?.get("plates")?.jsonArray ?: JsonArray(emptyList())
        plateArray.forEachIndexed { fallbackIndex, element ->
            val obj = element as? JsonObject ?: return@forEachIndexed
            val index = obj.int("index") ?: (fallbackIndex + 1)
            val hasThumbnail = obj.str("has_thumbnail") == "true"
            val url = obj.str("thumbnail_url")?.let { client.resolve(profile, it) }
                ?: if (hasThumbnail) client.resolve(profile, "/api/v1/library/files/$id/plate-thumbnail/$index") else null
            if (url != null) {
                previews += FilePreview(
                    url = url,
                    label = obj.str("name")?.takeIf { it.isNotBlank() } ?: "Plate $index",
                )
            }
        }
        if (previews.isEmpty() && file.thumbnailUrl != null) {
            previews += FilePreview(file.thumbnailUrl, "Preview")
        }
        return previews
    }

    suspend fun timelapses(profile: PrinterProfile, apiKey: String?): List<Timelapse> {
        val response = runCatching {
            client.get(profile, apiKey, "/api/v1/archives/", mapOf("limit" to "100"))
        }.getOrNull() ?: return emptyList()
        val archives = when (val result = response) {
            is JsonArray -> result
            is JsonObject -> result["items"]?.jsonArray ?: result["archives"]?.jsonArray
            else -> null
        } ?: return emptyList()
        return archives.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (obj["timelapse_path"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()) return@mapNotNull null
            val name = obj["print_name"]?.jsonPrimitive?.contentOrNull
                ?: obj["filename"]?.jsonPrimitive?.contentOrNull
                ?: "Timelapse $id"
            Timelapse(id = id, name = "$name.mp4", mimeType = "video/mp4")
        }
    }

    suspend fun timelapseBytes(
        profile: PrinterProfile,
        apiKey: String?,
        item: Timelapse,
    ): ByteArray? = runCatching {
        client.download(profile, apiKey, "/api/v1/archives/${item.id}/timelapse")
    }.getOrNull()

    suspend fun deleteFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): CommandResult {
        val id = file.id.toIntOrNull() ?: return CommandResult.Failure("Invalid Bambuddy file id")
        return runCatching {
            client.delete(profile, apiKey, "/api/v1/library/files/$id")
            CommandResult.Success("Deleted ${file.name}")
        }.getOrElse { CommandResult.Failure(it.message ?: "Delete failed") }
    }

    suspend fun renameFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        newName: String,
    ): CommandResult {
        val id = file.id.toIntOrNull() ?: return CommandResult.Failure("Invalid Bambuddy file id")
        return runCatching {
            client.put(
                profile,
                apiKey,
                "/api/v1/library/files/$id",
                kotlinx.serialization.json.buildJsonObject { put("filename", newName) },
            )
            CommandResult.Success("Renamed to $newName")
        }.getOrElse { CommandResult.Failure(it.message ?: "Rename failed") }
    }

    suspend fun moveFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        destination: PrinterFolder?,
    ): CommandResult {
        val fileId = file.id.toIntOrNull() ?: return CommandResult.Failure("Invalid Bambuddy file id")
        val folderId = destination?.id?.toIntOrNull()
        return runCatching {
            client.post(
                profile,
                apiKey,
                "/api/v1/library/files/move",
                body = kotlinx.serialization.json.buildJsonObject {
                    put("file_ids", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(fileId)) })
                    if (folderId != null) {
                        put("folder_id", folderId)
                    } else {
                        put("folder_id", kotlinx.serialization.json.JsonNull)
                    }
                },
            )
            CommandResult.Success("Moved ${file.name}")
        }.getOrElse { CommandResult.Failure(it.message ?: "Move failed") }
    }

    suspend fun downloadFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): ByteArray? {
        val id = file.id.toIntOrNull() ?: return null
        return runCatching {
            client.download(profile, apiKey, "/api/v1/library/files/$id/download")
        }.getOrNull()
    }

    suspend fun uploadFile(
        profile: PrinterProfile,
        apiKey: String?,
        fileName: String,
        bytes: ByteArray,
        folder: String?,
    ): CommandResult = runCatching {
        client.upload(profile, apiKey, fileName, bytes, folder)
        CommandResult.Success("Uploaded $fileName")
    }.getOrElse { CommandResult.Failure(it.message ?: "Upload failed") }

}
