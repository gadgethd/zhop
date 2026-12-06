package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class MoonrakerFilesApi(private val client: MoonrakerClient) {
    suspend fun listFiles(profile: PrinterProfile, apiKey: String?): List<PrintFile> =
        listFiles(profile, apiKey, null)

    suspend fun listFiles(
        profile: PrinterProfile,
        apiKey: String?,
        folder: PrinterFolder?,
    ): List<PrintFile> {
        val directory = directoryPath(folder)
        val response = runCatching {
            client.get(profile, apiKey, "/server/files/directory", mapOf("path" to directory))
        }.getOrNull() ?: return emptyList()
        val files = response.jsonObject["result"]?.jsonObject?.get("files")?.jsonArray ?: return emptyList()
        return files.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val fileName = obj["filename"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val relative = folder?.path?.takeIf { it.isNotBlank() }?.let { "$it/$fileName" } ?: fileName
            PrintFile(
                id = relative,
                name = fileName,
                path = relative,
                sizeBytes = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                modifiedEpochSeconds = obj["modified"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong(),
            )
        }.sortedByDescending { it.modifiedEpochSeconds ?: 0 }
    }

    suspend fun folders(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
    ): List<PrinterFolder> {
        val directory = directoryPath(parent)
        val response = runCatching {
            client.get(profile, apiKey, "/server/files/directory", mapOf("path" to directory))
        }.getOrNull() ?: return emptyList()
        val dirs = response.jsonObject["result"]?.jsonObject?.get("dirs")?.jsonArray ?: return emptyList()
        return dirs.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj["dirname"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (name.startsWith(".")) return@mapNotNull null
            val parentPath = parent?.path?.takeIf { it.isNotBlank() }
            PrinterFolder(
                id = listOfNotNull(parentPath, name).joinToString("/"),
                name = name,
                parentId = parent?.id,
                path = listOfNotNull(parentPath, name).joinToString("/"),
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun directoryPath(folder: PrinterFolder?): String {
        val relative = folder?.path?.takeIf { it.isNotBlank() }
        return if (relative == null) "gcodes" else "gcodes/$relative"
    }

    suspend fun createFolder(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
        name: String,
    ): CommandResult = runCatching {
        val parentPath = parent?.path?.takeIf { it.isNotBlank() }
        val path = listOfNotNull("gcodes", parentPath, name).joinToString("/")
        client.post(profile, apiKey, "/server/files/mkdir", mapOf("path" to path))
        CommandResult.Success("Folder created")
    }.getOrElse { CommandResult.Failure(it.message ?: "Create folder failed") }

    suspend fun deleteFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): CommandResult {
        val path = file.path ?: file.name
        return runCatching {
            client.delete(profile, apiKey, "/server/files/gcodes/$path")
            CommandResult.Success("Deleted ${file.name}")
        }.getOrElse { CommandResult.Failure(it.message ?: "Delete failed") }
    }

    suspend fun renameFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        newName: String,
    ): CommandResult = runCatching {
        val path = file.path ?: file.name
        val parent = path.substringBeforeLast('/', "")
        val source = "gcodes/$path"
        val destination = listOfNotNull("gcodes", parent.takeIf { it.isNotBlank() }, newName).joinToString("/")
        client.post(profile, apiKey, "/server/files/move", mapOf("source" to source, "dest" to destination))
        CommandResult.Success("Renamed to $newName")
    }.getOrElse { CommandResult.Failure(it.message ?: "Rename failed") }

    suspend fun moveFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        destination: PrinterFolder?,
    ): CommandResult = runCatching {
        val path = file.path ?: file.name
        val folder = destination?.path?.takeIf { it.isNotBlank() }
            ?: destination?.name?.takeIf { it.isNotBlank() }
        val source = "gcodes/$path"
        val target = listOfNotNull("gcodes", folder, file.name).joinToString("/")
        client.post(profile, apiKey, "/server/files/move", mapOf("source" to source, "dest" to target))
        CommandResult.Success("Moved ${file.name}")
    }.getOrElse { CommandResult.Failure(it.message ?: "Move failed") }

    suspend fun downloadFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): ByteArray? {
        val path = file.path ?: file.name
        return runCatching {
            client.download(profile, apiKey, "/server/files/gcodes/$path")
        }.getOrNull()
    }

    suspend fun uploadFile(
        profile: PrinterProfile,
        apiKey: String?,
        fileName: String,
        bytes: ByteArray,
        folder: String?,
    ): CommandResult = runCatching {
        client.upload(profile, apiKey, fileName, bytes, folder ?: "gcodes")
        CommandResult.Success("Uploaded $fileName")
    }.getOrElse { CommandResult.Failure(it.message ?: "Upload failed") }

    suspend fun timelapses(profile: PrinterProfile, apiKey: String?): List<Timelapse> {
        val response = runCatching {
            client.get(profile, apiKey, "/server/files/list", mapOf("root" to "timelapse"))
        }.getOrNull() ?: return emptyList()
        val files = response.jsonObject["result"]?.jsonArray ?: return emptyList()
        return files.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val path = obj["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val extension = path.substringAfterLast('.', "").lowercase()
            val mime = when (extension) {
                "mp4" -> "video/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                else -> return@mapNotNull null
            }
            Timelapse(id = path, name = path, mimeType = mime)
        }.sortedByDescending { it.name }
    }

    suspend fun timelapseBytes(
        profile: PrinterProfile,
        apiKey: String?,
        item: Timelapse,
    ): ByteArray? = runCatching {
        client.download(profile, apiKey, "/server/files/timelapse/${item.id}")
    }.getOrNull()

    suspend fun filePreviews(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): List<FilePreview> {
        val filename = file.path ?: file.name
        val result = runCatching {
            client.get(profile, apiKey, "/server/files/metadata", mapOf("filename" to filename))
                .jsonObject["result"]?.jsonObject
        }.getOrNull() ?: return emptyList()
        val thumbnails = result["thumbnails"]?.jsonArray ?: return emptyList()
        return thumbnails.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val relative = obj["relative_path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            FilePreview(
                url = client.resolve(profile, "/server/files/gcodes/${encodePath(relative)}"),
                label = "Preview",
                width = obj["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
                height = obj["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
            )
        }.sortedByDescending { (it.width ?: 0) * (it.height ?: 0) }.take(1)
    }

    private fun encodePath(path: String): String = path.split("/").joinToString("/") {
        java.net.URLEncoder.encode(it, java.nio.charset.StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

}
