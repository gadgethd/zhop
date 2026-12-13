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
import io.github.hermesgadget.zhop.driver.api.DriverException
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import io.github.hermesgadget.zhop.driver.api.PrinterSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

data class BackupImportResult(
    val imported: Int = 0,
    val groups: Int = 0,
    val groupList: List<PrinterGroup> = emptyList(),
    val settings: BackupSettings? = null,
    val error: String? = null,
)

class FleetRepository internal constructor(
    private val profileStore: ProfileStore,
    private val secretStore: SecretStore,
    drivers: List<PrinterDriver>,
    scope: CoroutineScope,
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(profileStore: ProfileStore, secretStore: SecretStore, drivers: List<PrinterDriver>) :
        this(profileStore, secretStore, drivers, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private val driversByType = drivers.associateBy { it.type }
    private val sessions = FleetSessions(drivers, scope)
    private val configuration = Mutex()
    @Volatile private var active = emptyMap<String, FleetEntry>()
    private val _profiles = MutableStateFlow<List<PrinterProfile>>(emptyList())
    val profiles: StateFlow<List<PrinterProfile>> = _profiles.asStateFlow()
    val snapshots: StateFlow<Map<String, PrinterSnapshot>> = sessions.snapshots

    init {
        scope.launch(storageDispatcher) {
            configuration.withLock {
                val stored = try {
                    profileStore.load()
                } catch (_: IOException) {
                    logger.warning("Could not load saved printer configuration")
                    return@withLock
                }
                publish(stored)
                reportCleanup(secretStore.prune(stored))
            }
        }
    }

    private fun publish(stored: StoredFleet) {
        val fleet = stored.profiles.associate { profile ->
            profile.id to FleetEntry(profile, secretStore.read(profile.id, stored.credentialRefs[profile.id]))
        }
        active = fleet
        sessions.reconcile(fleet)
        _profiles.value = stored.profiles
    }

    fun profile(id: String): PrinterProfile? = active[id]?.profile

    fun capabilities(id: String): Set<Capability> {
        val entry = active[id] ?: return emptySet()
        return if (entry.credential.failureMessage == null) sessionFor(entry)?.capabilities.orEmpty()
        else driversByType[entry.profile.driver]?.capabilities(entry.profile).orEmpty()
    }

    private fun sessionFor(entry: FleetEntry?): PrinterSession? {
        entry ?: return null
        val problem = entry.credential.failureMessage
        if (problem != null) throw DriverException(problem, FailureKind.AUTH)
        return driversByType[entry.profile.driver]?.bind(entry.profile, entry.credential.valueOrNull)
    }

    suspend fun saveProfile(profile: PrinterProfile, apiKey: String?): Boolean {
        // A save already issued for an existing row must not undo a concurrent deletion.
        val wasPresent = profile.id in active
        return saveEntries(listOf(BackupPrinter(profile, apiKey)), requireExisting = wasPresent).committed
    }

    suspend fun saveProfiles(profiles: List<PrinterProfile>, apiKey: String?): Boolean =
        saveEntries(profiles.map { BackupPrinter(it, apiKey) }).committed

    /** The only current caller reorders rows. Merge order only, never stale profile fields or IDs. */
    suspend fun updateProfiles(profiles: List<PrinterProfile>): Boolean = mutate { current, _ ->
        val order = profiles.associate { it.id to it.sortOrder }
        if (!current.profiles.map { it.id }.containsAll(order.keys)) throw Rejected(MutationFailure.MISSING)
        current.copy(profiles = current.profiles.map { it.copy(sortOrder = order[it.id] ?: it.sortOrder) })
    }.committed

    private suspend fun saveEntries(
        entries: List<BackupPrinter>,
        requireExisting: Boolean = false,
        restore: PendingRestore? = null,
    ): MutationResult = mutate(restore) { current, staged ->
        val profiles = current.profiles.associateBy { it.id }.toMutableMap()
        val refs = current.credentialRefs.toMutableMap()
        for ((profile, suppliedKey) in entries.associateBy { it.profile.id }.values) {
            val exists = profile.id in profiles
            if (requireExisting && !exists) throw Rejected(MutationFailure.MISSING)
            val key = suppliedKey?.takeIf { it.isNotBlank() }
            if (key != null) {
                val revision = UUID.randomUUID().toString()
                // SharedPreferences can update its memory even when commit() returns false.
                staged += revision
                if (!secretStore.stage(revision, key)) throw Rejected(MutationFailure.CREDENTIAL)
                refs[profile.id] = revision
            } else if (!exists) {
                refs[profile.id] = "" // A new row never adopts a left-over legacy key by ID.
            }
            profiles[profile.id] = profile
        }
        StoredFleet(profiles.values.toList(), refs)
    }

    private enum class MutationFailure(val message: String) {
        CREDENTIAL("A saved key could not be written"),
        CORRUPT("Saved printer configuration is corrupt"),
        STORAGE("Saved printer configuration could not be written"),
        MISSING("Printer no longer exists"),
    }

    private class Rejected(val failure: MutationFailure) : Exception()
    private data class MutationResult(val failure: MutationFailure? = null, val cleanupComplete: Boolean = true) {
        val committed: Boolean get() = failure == null
    }

    /** The DataStore edit is the commit point. Only unreferenced encrypted slots are ever retired. */
    private suspend fun mutate(restore: PendingRestore? = null, transform: (StoredFleet, MutableList<String>) -> StoredFleet): MutationResult =
        withContext(storageDispatcher) {
            configuration.withLock {
                // Once staging starts, finish the transaction and publish even if the caller leaves its screen.
                withContext(NonCancellable) {
                    val staged = mutableListOf<String>()
                    val retired = mutableListOf<Pair<String, String?>>()
                    var failure: MutationFailure? = null
                    val committed = try {
                        profileStore.update(restore) { before ->
                            val after = transform(before, staged)
                            val afterIds = after.profiles.map { it.id }.toSet()
                            before.profiles.forEach { old ->
                                val ref = before.credentialRefs[old.id]
                                if (old.id !in afterIds || ref != after.credentialRefs[old.id]) retired += old.id to ref
                            }
                            after
                        }
                    } catch (e: Rejected) {
                        failure = e.failure
                        null
                    } catch (_: CorruptProfiles) {
                        failure = MutationFailure.CORRUPT
                        null
                    } catch (_: IOException) {
                        failure = MutationFailure.STORAGE
                        null
                    }
                    if (committed != null) publish(committed)
                    val obsolete = if (committed == null) staged.map { "" to it } else retired
                    var clean = true
                    for ((id, ref) in obsolete) if (!secretStore.retire(id, ref)) clean = false
                    reportCleanup(clean)
                    MutationResult(failure, clean)
                }
            }
        }

    private fun reportCleanup(clean: Boolean) {
        if (!clean) logger.warning("Could not erase all inactive encrypted printer keys; cleanup will retry at startup")
    }

    private companion object {
        val logger: Logger = Logger.getLogger(FleetRepository::class.java.name)
    }

    fun exportBackup(
        groups: List<PrinterGroup>,
        settings: BackupSettings,
        includeSecrets: Boolean,
    ): String {
        val fleet = active
        val backup = FleetBackup(
            exportedAt = Instant.now().toString(),
            printers = fleet.values.map { (profile, credential) ->
                BackupPrinter(profile, if (includeSecrets) credential.valueOrNull else null)
            },
            groups = groups,
            settings = settings,
        )
        return ZhopJson.encodeToString(FleetBackup.serializer(), backup)
    }

    internal fun previewBackup(raw: String): FleetBackup {
        val backup = ZhopJson.decodeFromString(FleetBackup.serializer(), raw)
        require(backup.app == "Zhop" || backup.app == "LayerFleet") { "This backup was made by another app." }
        require(backup.version == 1) { "Unsupported backup version." }
        val entries = backup.printers
        require(entries.none { it.profile.id.isBlank() || it.profile.name.isBlank() || it.profile.baseUrl.isBlank() } &&
            entries.distinctBy { it.profile.id }.size == entries.size
        ) { "The backup contains invalid or duplicate printer records." }
        require(backup.groups.none { it.id.isBlank() || it.name.isBlank() || it.printerIds.any(String::isBlank) } &&
            backup.groups.distinctBy { it.id }.size == backup.groups.size
        ) { "The backup contains invalid or duplicate groups." }
        return backup
    }

    internal suspend fun pendingRestore() = profileStore.pendingRestore()

    internal suspend fun finishRestore(request: PendingRestore, settings: SettingsStore) {
        settings.restore(request)
        profileStore.clearRestore(request.id)
    }

    suspend fun importBackup(raw: String, replaceGroups: Boolean = false): BackupImportResult {
        val backup = try { previewBackup(raw) } catch (_: IllegalArgumentException) {
            return BackupImportResult(error = "Invalid or unsupported backup. No printers were imported.")
        }
        val entries = backup.printers
        val restore = PendingRestore(UUID.randomUUID().toString(), backup.groups, backup.settings, replaceGroups)
        val result = saveEntries(entries, restore = restore)
        result.failure?.let {
            return BackupImportResult(error = "${it.message}. No printers were imported.")
        }
        return BackupImportResult(
            imported = entries.size,
            groups = backup.groups.size,
            groupList = backup.groups,
            settings = backup.settings,
        )
    }

    fun hasSecret(id: String): Boolean = active[id]?.credential is CredentialRead.Present

    suspend fun clearSecret(id: String): Boolean = clearSavedSecret(id)

    internal suspend fun clearSavedSecret(id: String): Boolean = mutate { current, _ ->
        if (current.profiles.none { it.id == id }) throw Rejected(MutationFailure.MISSING)
        current.copy(credentialRefs = current.credentialRefs + (id to ""))
    }.let { it.committed && it.cleanupComplete }

    /** Returns whether the profile was removed; any failed key erasure is retried at startup. */
    suspend fun removeProfile(id: String): Boolean = mutate { current, _ ->
        if (current.profiles.none { it.id == id }) throw Rejected(MutationFailure.MISSING)
        StoredFleet(current.profiles.filterNot { it.id == id }, current.credentialRefs - id)
    }.committed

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
        val fleet = active
        val source = fleet[sourceId]?.profile ?: return emptyList()
        return fleet.values.map { it.profile }
            .filter { it.id != sourceId && it.driver == source.driver && it.visible }
            .sortedBy { it.sortOrder }
    }

    suspend fun startFleetPrint(
        sourceId: String,
        targetId: String,
        file: PrintFile,
        options: StartOptions = StartOptions(),
    ): CommandResult = withContext(Dispatchers.IO) {
        val fleet = active
        val source = fleet[sourceId] ?: return@withContext CommandResult.Failure("Source printer not found")
        val target = fleet[targetId] ?: return@withContext CommandResult.Failure("Target printer not found")
        if (source.profile.driver != target.profile.driver) {
            return@withContext CommandResult.Failure(
                "Fleet print needs printers on the same driver",
                FailureKind.UNSUPPORTED,
            )
        }
        runCatching {
            val sourceSession = sessionFor(source)
                ?: return@runCatching CommandResult.Failure("Source printer is unavailable")
            val targetSession = sessionFor(target)
                ?: return@runCatching CommandResult.Failure("Target printer is unavailable")
            var targetFile = file
            if (targetId != sourceId) {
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
                (it as? DriverException)?.kind ?: FailureKind.UNKNOWN,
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
        runCatching { sessionFor(active[id])?.let { block(it) } ?: fallback }
            .getOrElse { if (it is CancellationException) throw it; fallback }
    }

    private suspend fun <T> readOrNull(
        id: String,
        block: suspend (PrinterSession) -> T?,
    ): T? = withContext(Dispatchers.IO) {
        runCatching { sessionFor(active[id])?.let { block(it) } }
            .getOrElse { if (it is CancellationException) throw it; null }
    }

    private suspend fun runCommand(
        id: String,
        defaultMessage: String,
        block: suspend (PrinterSession) -> CommandResult,
    ): CommandResult = withContext(Dispatchers.IO) {
        runCatching {
            val session = sessionFor(active[id]) ?: return@runCatching CommandResult.Failure("Printer not found")
            block(session)
        }.getOrElse {
            if (it is CancellationException) throw it
            CommandResult.Failure(
                it.message ?: defaultMessage,
                (it as? DriverException)?.kind ?: FailureKind.UNKNOWN,
            )
        }
    }

    fun newProfileId(): String = UUID.randomUUID().toString()

    fun nextSortOrder(): Int = (profiles.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
}
