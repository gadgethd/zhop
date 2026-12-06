package io.github.hermesgadget.zhop.driver.api

import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.DriverType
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
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import kotlinx.coroutines.flow.Flow

interface PrinterDriver {
    val type: DriverType

    fun bind(profile: PrinterProfile, apiKey: String?): PrinterSession =
        BoundPrinterSession(this, profile, apiKey)

    fun capabilities(profile: PrinterProfile): Set<Capability>

    suspend fun probe(profile: PrinterProfile, apiKey: String?): ProbeResult

    fun observe(profile: PrinterProfile, apiKey: String?): Flow<PrinterSnapshot>

    suspend fun execute(
        profile: PrinterProfile,
        apiKey: String?,
        command: PrinterCommand,
    ): CommandResult

    suspend fun listFiles(profile: PrinterProfile, apiKey: String?): List<PrintFile>

    suspend fun createFolder(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder?,
        name: String,
    ): CommandResult = CommandResult.Failure("Folders are not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun listFiles(
        profile: PrinterProfile,
        apiKey: String?,
        folder: PrinterFolder?,
    ): List<PrintFile> = listFiles(profile, apiKey)

    suspend fun folders(
        profile: PrinterProfile,
        apiKey: String?,
        parent: PrinterFolder? = null,
    ): List<PrinterFolder> = emptyList()

    suspend fun filePreviews(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
    ): List<FilePreview> = emptyList()

    suspend fun deleteFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): CommandResult =
        CommandResult.Failure("File deletion is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun downloadFile(profile: PrinterProfile, apiKey: String?, file: PrintFile): ByteArray? = null

    suspend fun uploadFile(
        profile: PrinterProfile,
        apiKey: String?,
        fileName: String,
        bytes: ByteArray,
        folder: String? = null,
    ): CommandResult = CommandResult.Failure(
        "File upload is not supported",
        io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED,
    )

    suspend fun renameFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        newName: String,
    ): CommandResult = CommandResult.Failure(
        "File renaming is not supported",
        io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED,
    )

    suspend fun moveFile(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        destination: PrinterFolder?,
    ): CommandResult = CommandResult.Failure(
        "Moving files is not supported",
        io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED,
    )

    suspend fun stageFileForPrint(
        profile: PrinterProfile,
        apiKey: String?,
        file: PrintFile,
        bytes: ByteArray,
    ): PrintFile? = null

    suspend fun macros(profile: PrinterProfile, apiKey: String?): List<Macro> = emptyList()

    suspend fun pins(profile: PrinterProfile, apiKey: String?): List<OutputPin> = emptyList()

    suspend fun history(profile: PrinterProfile, apiKey: String?, limit: Int = 50): List<HistoryEntry> = emptyList()

    suspend fun reprintHistory(profile: PrinterProfile, apiKey: String?, entry: HistoryEntry): CommandResult =
        CommandResult.Failure("Reprint is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun queue(profile: PrinterProfile, apiKey: String?): List<QueueItem> = emptyList()

    suspend fun cancelQueueItem(profile: PrinterProfile, apiKey: String?, item: QueueItem): CommandResult =
        CommandResult.Failure("Queue is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun queueStart(profile: PrinterProfile, apiKey: String?): CommandResult =
        CommandResult.Failure("Queue is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun queuePause(profile: PrinterProfile, apiKey: String?): CommandResult =
        CommandResult.Failure("Queue is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun moveQueueItem(
        profile: PrinterProfile,
        apiKey: String?,
        item: QueueItem,
        newPosition: Int,
        items: List<QueueItem>,
    ): CommandResult = CommandResult.Failure("Queue reordering is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun powerDevices(profile: PrinterProfile, apiKey: String?): List<PowerDevice> = emptyList()

    suspend fun setPower(profile: PrinterProfile, apiKey: String?, deviceId: String, on: Boolean): CommandResult =
        CommandResult.Failure("Power control is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun maintenance(profile: PrinterProfile, apiKey: String?): List<MaintenanceItem> = emptyList()

    suspend fun spoolman(profile: PrinterProfile, apiKey: String?): SpoolmanStatus = SpoolmanStatus()

    suspend fun configuration(profile: PrinterProfile, apiKey: String?): String? = null

    suspend fun bedMesh(profile: PrinterProfile, apiKey: String?): BedMesh? = null

    suspend fun timelapses(profile: PrinterProfile, apiKey: String?): List<Timelapse> = emptyList()

    suspend fun timelapseBytes(profile: PrinterProfile, apiKey: String?, item: Timelapse): ByteArray? = null

    suspend fun performMaintenance(profile: PrinterProfile, apiKey: String?, itemId: String): CommandResult =
        CommandResult.Failure("Maintenance is not supported", io.github.hermesgadget.zhop.core.model.FailureKind.UNSUPPORTED)

    suspend fun updates(profile: PrinterProfile, apiKey: String?): List<UpdateInfo> = emptyList()

}

class DriverException(
    message: String,
    val kind: io.github.hermesgadget.zhop.core.model.FailureKind =
        io.github.hermesgadget.zhop.core.model.FailureKind.UNKNOWN,
    cause: Throwable? = null,
) : Exception(message, cause)
