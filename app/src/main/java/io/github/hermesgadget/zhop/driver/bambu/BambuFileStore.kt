package io.github.hermesgadget.zhop.driver.bambu

import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/** FTPS storage operations for one direct Bambu printer. */
internal class BambuFileStore(private val host: String, private val accessCode: String) {
    suspend fun listFiles(folder: PrinterFolder?): List<PrintFile> {
        val directory = folder?.path ?: "/"
        return runCatching {
            ftps().use { client ->
                client.list(directory)
                    .filter {
                        !it.isDirectory &&
                            (it.name.endsWith(".3mf", true) || it.name.endsWith(".gcode", true))
                    }
                    .filterNot { it.name.startsWith(".") }
                    .map { entry ->
                        val prefix = folder?.path?.takeIf { it != "/" } ?: ""
                        val path = "$prefix/${entry.name}".replace("//", "/")
                        PrintFile(
                            id = path,
                            name = entry.name,
                            path = path,
                            sizeBytes = entry.size,
                            modifiedEpochSeconds = entry.modifiedEpochSeconds,
                        )
                    }
            }
        }.getOrDefault(emptyList())
    }

    fun folders(parent: PrinterFolder?): List<PrinterFolder> {
        val directory = parent?.path ?: "/"
        return runCatching {
            ftps().use { client ->
                client.list(directory).filter { it.isDirectory }.map { entry ->
                    val path = "${directory.trimEnd('/')}/${entry.name}".replace("//", "/")
                    PrinterFolder(id = path, name = entry.name, parentId = parent?.id, path = path)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun createFolder(parent: PrinterFolder?, name: String): CommandResult {
        val safeName = safeName(name) ?: return CommandResult.Failure("Invalid folder name")
        val path = "${parent?.path?.trimEnd('/') ?: ""}/$safeName".replace("//", "/")
        return runCatching {
            ftps().use { it.makeDirectory(path) }
            CommandResult.Success("Created $safeName")
        }.getOrElse { CommandResult.Failure(it.message ?: "FTP folder creation failed", FailureKind.UNKNOWN) }
    }

    fun deleteFile(file: PrintFile): CommandResult = runCatching {
        ftps().use { it.delete(file.path ?: file.name) }
        CommandResult.Success("Deleted ${file.name}")
    }.getOrElse { CommandResult.Failure(it.message ?: "FTP delete failed", FailureKind.UNKNOWN) }

    fun downloadFile(file: PrintFile): ByteArray? = runCatching {
        ftps().use { it.retrieve(file.path ?: file.name) }
    }.getOrNull()

    fun uploadFile(fileName: String, bytes: ByteArray, folder: String?): CommandResult {
        val safeName = safeName(fileName) ?: return CommandResult.Failure("Invalid file name")
        val directory = (folder?.trim()?.ifBlank { "/" } ?: "/").trimEnd('/')
        val remote = "$directory/$safeName".replace("//", "/")
        return runCatching {
            ftps().use { it.store(remote, bytes) }
            CommandResult.Success("Uploaded $safeName")
        }.getOrElse { CommandResult.Failure(it.message ?: "FTP upload failed", FailureKind.UNKNOWN) }
    }

    fun stageFileForPrint(file: PrintFile, bytes: ByteArray): PrintFile? {
        val result = uploadFile(file.name, bytes, null)
        if (result is CommandResult.Failure) return null
        return file.copy(id = "/${file.name}", path = "/${file.name}")
    }

    fun renameFile(file: PrintFile, newName: String): CommandResult {
        val safeName = safeName(newName) ?: return CommandResult.Failure("Invalid file name")
        val oldPath = file.path ?: file.name
        val parent = oldPath.substringBeforeLast('/', "")
        return runCatching {
            ftps().use { it.rename(oldPath, "$parent/$safeName".replace("//", "/")) }
            CommandResult.Success("Renamed ${file.name}")
        }.getOrElse { CommandResult.Failure(it.message ?: "FTP rename failed", FailureKind.UNKNOWN) }
    }

    fun moveFile(file: PrintFile, destination: PrinterFolder?): CommandResult {
        val oldPath = file.path ?: file.name
        val target = "${destination?.path?.trimEnd('/') ?: "/"}/${file.name}".replace("//", "/")
        return runCatching {
            ftps().use { it.rename(oldPath, target) }
            CommandResult.Success("Moved ${file.name}")
        }.getOrElse { CommandResult.Failure(it.message ?: "FTP move failed", FailureKind.UNKNOWN) }
    }

    fun filePreviews(file: PrintFile): List<FilePreview> {
        val bytes = downloadFile(file) ?: return emptyList()
        val image = extractPlatePng(bytes) ?: return emptyList()
        return listOf(
            FilePreview(
                url = "data:image/png;base64," + Base64.getEncoder().encodeToString(image),
                label = "Plate 1 · ${file.name}",
            ),
        )
    }

    private fun ftps(): BambuFtpsClient = BambuFtpsClient.connect(host, accessCode)

    private fun safeName(value: String): String? {
        val name = value.substringAfterLast('/').substringAfterLast('\\').trim()
            .replace(Regex("[\\r\\n]"), "_")
        return name.takeIf { it.isNotBlank() && it != "." && it != ".." }
    }

    private fun extractPlatePng(archive: ByteArray): ByteArray? {
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && (name.endsWith("/plate_1.png") || name == "Metadata/plate_1.png")) {
                    val out = ByteArrayOutputStream()
                    zip.copyTo(out)
                    return out.toByteArray().takeIf { it.size > 100 }
                }
                entry = zip.nextEntry
            }
        }
        return null
    }
}
