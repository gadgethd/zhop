package io.github.hermesgadget.zhop.driver.api

import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.OutputPin
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import kotlinx.coroutines.flow.Flow

/**
 * A driver bound to one saved printer and one credential revision. Callers no
 * longer pass the profile and API key through every feature method; that binding
 * is resolved once by the repository/session registry and shared by observation,
 * commands, files and camera access.
 */
interface PrinterSession {
    val profile: PrinterProfile
    val capabilities: Set<Capability>

    fun observe(): Flow<PrinterSnapshot>
    suspend fun execute(command: PrinterCommand): CommandResult

    suspend fun listFiles(folder: PrinterFolder? = null): List<PrintFile>
    suspend fun createFolder(parent: PrinterFolder?, name: String): CommandResult
    suspend fun folders(parent: PrinterFolder? = null): List<PrinterFolder>
    suspend fun filePreviews(file: PrintFile): List<FilePreview>
    suspend fun deleteFile(file: PrintFile): CommandResult
    suspend fun downloadFile(file: PrintFile): ByteArray?
    suspend fun uploadFile(fileName: String, bytes: ByteArray, folder: String? = null): CommandResult
    suspend fun renameFile(file: PrintFile, newName: String): CommandResult
    suspend fun moveFile(file: PrintFile, destination: PrinterFolder?): CommandResult

    /**
     * Copies a file into this session's storage and returns the target-owned
     * reference. Null means the target cannot safely import a file from another
     * server; callers must not guess a protocol path.
     */
    suspend fun stageFileForPrint(file: PrintFile, bytes: ByteArray): PrintFile? = null

    suspend fun macros(): List<Macro>
    suspend fun pins(): List<OutputPin>
    suspend fun history(limit: Int = 50): List<HistoryEntry>
    suspend fun reprintHistory(entry: HistoryEntry): CommandResult
    suspend fun queue(): List<QueueItem>
    suspend fun cancelQueueItem(item: QueueItem): CommandResult
    suspend fun queueStart(): CommandResult
    suspend fun queuePause(): CommandResult
    suspend fun moveQueueItem(item: QueueItem, newPosition: Int, items: List<QueueItem>): CommandResult
    suspend fun powerDevices(): List<PowerDevice>
    suspend fun setPower(deviceId: String, on: Boolean): CommandResult
    suspend fun maintenance(): List<MaintenanceItem>
    suspend fun spoolman(): SpoolmanStatus
    suspend fun configuration(): String?
    suspend fun bedMesh(): BedMesh?
    suspend fun timelapses(): List<Timelapse>
    suspend fun timelapseBytes(item: Timelapse): ByteArray?
    suspend fun performMaintenance(itemId: String): CommandResult
    suspend fun updates(): List<UpdateInfo>
}

/**
 * Compatibility adapter used while the legacy [PrinterDriver] operations are
 * migrated behind sessions. It keeps the binding in one place and is the only
 * place where the profile/key tuple crosses into a driver call.
 */
internal class BoundPrinterSession(
    private val driver: PrinterDriver,
    override val profile: PrinterProfile,
    private val apiKey: String?,
) : PrinterSession {
    override val capabilities: Set<Capability> get() = driver.capabilities(profile)
    override fun observe(): Flow<PrinterSnapshot> = driver.observe(profile, apiKey)
    override suspend fun execute(command: PrinterCommand) = driver.execute(profile, apiKey, command)

    override suspend fun listFiles(folder: PrinterFolder?) = driver.listFiles(profile, apiKey, folder)
    override suspend fun createFolder(parent: PrinterFolder?, name: String) =
        driver.createFolder(profile, apiKey, parent, name)
    override suspend fun folders(parent: PrinterFolder?) = driver.folders(profile, apiKey, parent)
    override suspend fun filePreviews(file: PrintFile) = driver.filePreviews(profile, apiKey, file)
    override suspend fun deleteFile(file: PrintFile) = driver.deleteFile(profile, apiKey, file)
    override suspend fun downloadFile(file: PrintFile) = driver.downloadFile(profile, apiKey, file)
    override suspend fun uploadFile(fileName: String, bytes: ByteArray, folder: String?) =
        driver.uploadFile(profile, apiKey, fileName, bytes, folder)
    override suspend fun renameFile(file: PrintFile, newName: String) =
        driver.renameFile(profile, apiKey, file, newName)
    override suspend fun moveFile(file: PrintFile, destination: PrinterFolder?) =
        driver.moveFile(profile, apiKey, file, destination)
    override suspend fun stageFileForPrint(file: PrintFile, bytes: ByteArray) =
        driver.stageFileForPrint(profile, apiKey, file, bytes)

    override suspend fun macros() = driver.macros(profile, apiKey)
    override suspend fun pins() = driver.pins(profile, apiKey)
    override suspend fun history(limit: Int) = driver.history(profile, apiKey, limit)
    override suspend fun reprintHistory(entry: HistoryEntry) = driver.reprintHistory(profile, apiKey, entry)
    override suspend fun queue() = driver.queue(profile, apiKey)
    override suspend fun cancelQueueItem(item: QueueItem) = driver.cancelQueueItem(profile, apiKey, item)
    override suspend fun queueStart() = driver.queueStart(profile, apiKey)
    override suspend fun queuePause() = driver.queuePause(profile, apiKey)
    override suspend fun moveQueueItem(item: QueueItem, newPosition: Int, items: List<QueueItem>) =
        driver.moveQueueItem(profile, apiKey, item, newPosition, items)
    override suspend fun powerDevices() = driver.powerDevices(profile, apiKey)
    override suspend fun setPower(deviceId: String, on: Boolean) = driver.setPower(profile, apiKey, deviceId, on)
    override suspend fun maintenance() = driver.maintenance(profile, apiKey)
    override suspend fun spoolman() = driver.spoolman(profile, apiKey)
    override suspend fun configuration() = driver.configuration(profile, apiKey)
    override suspend fun bedMesh() = driver.bedMesh(profile, apiKey)
    override suspend fun timelapses() = driver.timelapses(profile, apiKey)
    override suspend fun timelapseBytes(item: Timelapse) = driver.timelapseBytes(profile, apiKey, item)
    override suspend fun performMaintenance(itemId: String) = driver.performMaintenance(profile, apiKey, itemId)
    override suspend fun updates() = driver.updates(profile, apiKey)
}
