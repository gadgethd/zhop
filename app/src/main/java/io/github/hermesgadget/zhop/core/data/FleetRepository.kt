package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.BackupPrinter
import io.github.hermesgadget.zhop.core.model.BackupSettings
import io.github.hermesgadget.zhop.core.model.FleetBackup
import io.github.hermesgadget.zhop.core.model.ZhopJson
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.DiscoveredPrinter
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.OutputPin
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.StartOptions
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import io.github.hermesgadget.zhop.driver.api.PrinterSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

data class BackupImportResult(
    val imported: Int = 0,
    val groups: Int = 0,
    val groupList: List<PrinterGroup> = emptyList(),
    val settings: BackupSettings? = null,
    val error: String? = null,
)

class FleetRepository(
    private val profileStore: ProfileStore,
    private val secretStore: SecretStore,
    drivers: List<PrinterDriver>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val driversByType = drivers.associateBy { it.type }
    private val sessions = FleetSessions(drivers, secretStore)

    val profiles: StateFlow<List<PrinterProfile>> = profileStore.profiles
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val snapshots: StateFlow<Map<String, PrinterSnapshot>> = sessions.snapshots

    init {
        scope.launch {
            profiles.collect { current -> sessions.sync(current) }
        }
    }

    fun profile(id: String): PrinterProfile? = profiles.value.firstOrNull { it.id == id }

    fun capabilities(id: String): Set<Capability> = sessionFor(id)?.capabilities ?: emptySet()

    private fun sessionFor(id: String): PrinterSession? {
        val profile = profile(id) ?: return null
        val driver = driversByType[profile.driver] ?: return null
        return driver.bind(profile, secretStore.get(id))
    }

    suspend fun saveProfile(profile: PrinterProfile, apiKey: String?): Boolean {
        if (!apiKey.isNullOrBlank() && !secretStore.put(profile.id, apiKey)) return false
        val saved = profileStore.save(profile)
        if (saved) sessions.sync(this.profiles.value)
        return saved
    }

    suspend fun saveProfiles(profiles: List<PrinterProfile>, apiKey: String?): Boolean {
        if (!apiKey.isNullOrBlank()) {
            val written = profiles.mapNotNull { profile ->
                if (secretStore.put(profile.id, apiKey)) null else profile.id
            }
            if (written.isNotEmpty()) {
                written.forEach { secretStore.remove(it) }
                return false
            }
        }
        val saved = profileStore.saveAll(profiles)
        if (saved) sessions.sync(profiles)
        return saved
    }

    suspend fun updateProfiles(profiles: List<PrinterProfile>) {
        profileStore.saveAll(profiles)
    }

    fun exportBackup(
        groups: List<PrinterGroup>,
        settings: BackupSettings,
        includeSecrets: Boolean,
    ): String {
        val backup = FleetBackup(
            exportedAt = Instant.now().toString(),
            printers = profiles.value.map { profile ->
                BackupPrinter(
                    profile = profile,
                    apiKey = if (includeSecrets) secretStore.get(profile.id) else null,
                )
            },
            groups = groups,
            settings = settings,
        )
        return ZhopJson.encodeToString(FleetBackup.serializer(), backup)
    }

    suspend fun importBackup(raw: String): BackupImportResult {
        val backup = runCatching {
            ZhopJson.decodeFromString(FleetBackup.serializer(), raw)
        }.getOrElse {
            return BackupImportResult(error = "This is not a Zhop backup file.")
        }
        if (backup.app != "Zhop" && backup.app != "LayerFleet") {
            return BackupImportResult(error = "This backup was made by another app.")
        }
        if (backup.version > 1) {
            return BackupImportResult(error = "This backup needs a newer version of Zhop.")
        }
        var imported = 0
        backup.printers.forEach { entry ->
            val profile = entry.profile
            if (profile.id.isBlank() || profile.name.isBlank() || profile.baseUrl.isBlank()) return@forEach
            if (!saveProfile(profile, entry.apiKey)) {
                return BackupImportResult(error = "Secure storage is unavailable; no passwords were imported.")
            }
            imported += 1
        }
        return BackupImportResult(
            imported = imported,
            groups = backup.groups.size,
            groupList = backup.groups,
            settings = backup.settings,
        )
    }

    fun hasSecret(id: String): Boolean = secretStore.get(id) != null

    fun clearSecret(id: String): Boolean {
        val cleared = secretStore.remove(id)
        if (cleared) sessions.sync(profiles.value)
        return cleared
    }

    suspend fun removeProfile(id: String) {
        secretStore.remove(id)
        profileStore.remove(id)
        sessions.sync(profiles.value)
    }

    suspend fun probe(profile: PrinterProfile, apiKey: String?): ProbeResult = withContext(Dispatchers.IO) {
        val driver = driversByType[profile.driver]
            ?: return@withContext ProbeResult(false, message = "Unsupported driver")
        runCatching { driver.probe(profile, apiKey) }
            .getOrElse {
                if (it is CancellationException) throw it
                ProbeResult(false, message = it.message ?: "Connection failed")
            }
    }

    suspend fun discover(profile: PrinterProfile, apiKey: String?): List<DiscoveredPrinter> = withContext(Dispatchers.IO) {
        val driver = driversByType[profile.driver] ?: return@withContext emptyList()
        runCatching { driver.probe(profile, apiKey).discoveredPrinters }
            .getOrElse { if (it is CancellationException) throw it; emptyList() }
    }

    fun fleetTargets(sourceId: String): List<PrinterProfile> {
        val source = profile(sourceId) ?: return emptyList()
        return profiles.value
            .filter { it.id != sourceId && it.driver == source.driver && it.visible }
            .sortedBy { it.sortOrder }
    }

    suspend fun startFleetPrint(
        sourceId: String,
        targetId: String,
        file: PrintFile,
        options: StartOptions = StartOptions(),
    ): CommandResult = withContext(Dispatchers.IO) {
        val source = profile(sourceId)
            ?: return@withContext CommandResult.Failure("Source printer not found")
        val target = profile(targetId)
            ?: return@withContext CommandResult.Failure("Target printer not found")
        if (source.driver != target.driver) {
            return@withContext CommandResult.Failure(
                "Fleet print needs printers on the same driver",
                FailureKind.UNSUPPORTED,
            )
        }
        val sourceSession = sessionFor(sourceId)
            ?: return@withContext CommandResult.Failure("Source printer is unavailable")
        val targetSession = sessionFor(targetId)
            ?: return@withContext CommandResult.Failure("Target printer is unavailable")
        runCatching {
            var targetFile = file
            if (target.id != source.id) {
                val bytes = sourceSession.downloadFile(file)
                    ?: return@runCatching CommandResult.Failure("Could not download the source file")
                targetFile = targetSession.stageFileForPrint(file, bytes)
                    ?: return@runCatching CommandResult.Failure(
                        "This target cannot import files from another server safely",
                        FailureKind.UNSUPPORTED,
                    )
            }
            targetSession.execute(PrinterCommand.StartFile(targetFile, options))
        }.getOrElse {
            if (it is CancellationException) throw it
            CommandResult.Failure(
                it.message ?: "Fleet print failed",
                (it as? io.github.hermesgadget.zhop.driver.api.DriverException)?.kind ?: FailureKind.UNKNOWN,
            )
        }
    }

    suspend fun execute(id: String, command: PrinterCommand): CommandResult =
        runCommand(id, "Command failed") { session -> session.execute(command) }

    suspend fun listFiles(id: String): List<PrintFile> = listFiles(id, null)

    suspend fun listFiles(id: String, folder: PrinterFolder?): List<PrintFile> =
        read(id, emptyList()) { session -> session.listFiles(folder) }

    suspend fun folders(id: String, parent: PrinterFolder? = null): List<PrinterFolder> =
        read(id, emptyList()) { session -> session.folders(parent) }

    suspend fun createFolder(id: String, parent: PrinterFolder?, name: String): CommandResult =
        runCommand(id, "Create folder failed") { session -> session.createFolder(parent, name)
        }

    suspend fun filePreviews(id: String, file: PrintFile): List<FilePreview> =
        read(id, emptyList()) { session -> session.filePreviews(file) }

    suspend fun macros(id: String): List<Macro> =
        read(id, emptyList()) { session -> session.macros() }

    suspend fun history(id: String, limit: Int = 50): List<HistoryEntry> =
        read(id, emptyList()) { session -> session.history(limit) }

    suspend fun reprintHistory(id: String, entry: HistoryEntry): CommandResult =
        runCommand(id, "Reprint failed") { session -> session.reprintHistory(entry) }

    suspend fun queue(id: String): List<QueueItem> =
        read(id, emptyList()) { session -> session.queue() }

    suspend fun cancelQueueItem(id: String, item: QueueItem): CommandResult =
        runCommand(id, "Cancel failed") { session -> session.cancelQueueItem(item) }

    suspend fun queueStart(id: String): CommandResult =
        runCommand(id, "Queue start failed") { session -> session.queueStart() }

    suspend fun queuePause(id: String): CommandResult =
        runCommand(id, "Queue pause failed") { session -> session.queuePause() }

    suspend fun moveQueueItem(id: String, item: QueueItem, newPosition: Int, items: List<QueueItem>): CommandResult =
        runCommand(id, "Queue reorder failed") { session -> session.moveQueueItem(item, newPosition, items)
        }

    suspend fun deleteFile(id: String, file: PrintFile): CommandResult =
        runCommand(id, "Delete failed") { session -> session.deleteFile(file) }

    suspend fun renameFile(id: String, file: PrintFile, newName: String): CommandResult =
        runCommand(id, "Rename failed") { session -> session.renameFile(file, newName) }

    suspend fun moveFile(id: String, file: PrintFile, destination: PrinterFolder?): CommandResult =
        runCommand(id, "Move failed") { session -> session.moveFile(file, destination) }

    suspend fun downloadFile(id: String, file: PrintFile): ByteArray? =
        readOrNull(id) { session -> session.downloadFile(file) }

    suspend fun uploadFile(id: String, fileName: String, bytes: ByteArray, folder: String? = null): CommandResult =
        runCommand(id, "Upload failed") { session -> session.uploadFile(fileName, bytes, folder)
        }

    suspend fun pins(id: String): List<OutputPin> =
        read(id, emptyList()) { session -> session.pins() }

    suspend fun powerDevices(id: String): List<PowerDevice> =
        read(id, emptyList()) { session -> session.powerDevices() }

    suspend fun setPower(id: String, deviceId: String, on: Boolean): CommandResult =
        runCommand(id, "Power action failed") { session -> session.setPower(deviceId, on) }

    suspend fun maintenance(id: String): List<MaintenanceItem> =
        read(id, emptyList()) { session -> session.maintenance() }

    suspend fun spoolman(id: String): SpoolmanStatus =
        read(id, SpoolmanStatus()) { session -> session.spoolman() }

    suspend fun configuration(id: String): String? =
        readOrNull(id) { session -> session.configuration() }

    suspend fun bedMesh(id: String): BedMesh? =
        readOrNull(id) { session -> session.bedMesh() }

    suspend fun timelapses(id: String): List<Timelapse> =
        read(id, emptyList()) { session -> session.timelapses() }

    suspend fun timelapseBytes(id: String, item: Timelapse): ByteArray? =
        readOrNull(id) { session -> session.timelapseBytes(item) }

    suspend fun performMaintenance(id: String, itemId: String): CommandResult =
        runCommand(id, "Maintenance action failed") { session -> session.performMaintenance(itemId)
        }

    suspend fun updates(id: String): List<UpdateInfo> =
        read(id, emptyList()) { session -> session.updates() }

    private suspend fun <T> read(
        id: String,
        fallback: T,
        block: suspend (PrinterSession) -> T,
    ): T = withContext(Dispatchers.IO) {
        val session = sessionFor(id) ?: return@withContext fallback
        runCatching { block(session) }
            .getOrElse { if (it is CancellationException) throw it; fallback }
    }

    private suspend fun <T> readOrNull(
        id: String,
        block: suspend (PrinterSession) -> T?,
    ): T? = withContext(Dispatchers.IO) {
        val session = sessionFor(id) ?: return@withContext null
        runCatching { block(session) }
            .getOrElse { if (it is CancellationException) throw it; null }
    }

    private suspend fun runCommand(
        id: String,
        defaultMessage: String,
        block: suspend (PrinterSession) -> CommandResult,
    ): CommandResult = withContext(Dispatchers.IO) {
        val session = sessionFor(id)
            ?: return@withContext CommandResult.Failure("Printer not found")
        runCatching { block(session) }.getOrElse {
            if (it is CancellationException) throw it
            CommandResult.Failure(
                it.message ?: defaultMessage,
                (it as? io.github.hermesgadget.zhop.driver.api.DriverException)?.kind ?: FailureKind.UNKNOWN,
            )
        }
    }

    fun newProfileId(): String = UUID.randomUUID().toString()

    fun nextSortOrder(): Int = (profiles.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
}
