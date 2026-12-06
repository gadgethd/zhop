package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.AutomaticBackupSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

internal interface BackupFolder {
    fun remember(tree: String): Boolean
    fun release(tree: String)
    fun hasAccess(tree: String): Boolean
    /** Record the exact created document only after the write completes. */
    suspend fun write(tree: String, name: String, data: String)
    /** Oldest first. Never return documents discovered just by matching names. */
    suspend fun ownedDocuments(tree: String): List<String>
    suspend fun remove(tree: String, document: String)
}

internal class BackupScheduler(
    private val settings: SettingsStore,
    private val folder: BackupFolder,
    private val schedule: suspend (intervalDays: Int?) -> Unit,
    private val export: suspend (AppSettings, includeSecrets: Boolean) -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()

    suspend fun selectFolder(tree: String) = change { before ->
        if (!folder.remember(tree)) throw BackupSettingsError("Choose a writable folder on this device.")
        try {
            settings.setAutomaticBackup(before.copy(destinationTreeUri = tree, lastFailureReason = null))
        } catch (e: Exception) {
            if (tree != before.destinationTreeUri) folder.release(tree)
            throw e
        }
        before.destinationTreeUri?.takeIf { it != tree }?.let(folder::release)
    }

    suspend fun setEnabled(enabled: Boolean) = change { before ->
        if (enabled) {
            if (before.destinationTreeUri?.let(folder::hasAccess) != true) {
                throw BackupSettingsError("Choose a writable folder on this device to enable backups.")
            }
            if (!before.enabled) {
                schedule(before.intervalDays)
                settings.setAutomaticBackup(before.copy(
                    enabled = true, nextRunAtEpochMillis = nextRun(before.intervalDays), lastFailureReason = null,
                ))
            }
        } else {
            settings.setAutomaticBackup(before.copy(enabled = false, nextRunAtEpochMillis = null))
            schedule(null)
        }
    }

    suspend fun setInterval(days: Int) = change { before ->
        if (days != before.intervalDays) {
            val updated = before.copy(intervalDays = days)
            if (updated.enabled) schedule(days)
            settings.setAutomaticBackup(updated.copy(nextRunAtEpochMillis = if (updated.enabled) nextRun(days) else null))
        }
    }

    suspend fun setRetention(count: Int) = change { settings.setAutomaticBackup(it.copy(retentionCount = count)) }
    suspend fun setIncludeSecrets(include: Boolean) = change { settings.setAutomaticBackup(it.copy(includeSecrets = include)) }

    private suspend fun change(action: suspend (AutomaticBackupSettings) -> Unit) {
        lock.withLock {
            // A Settings screen leaving composition must not interrupt a grant/schedule change halfway through.
            withContext(NonCancellable) { action(settings.settings.first().automaticBackup) }
        }
    }

    suspend fun run() = lock.withLock {
        val current = settings.settings.first()
        val backup = current.automaticBackup
        if (!backup.enabled) return@withLock
        val tree = backup.destinationTreeUri
        if (tree == null || !folder.hasAccess(tree)) {
            disableForLostFolder(backup)
            return@withLock
        }

        val payload = try {
            export(current, backup.includeSecrets)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            finish(backup, failure = "Could not read the saved printers or settings.")
            return@withLock
        }
        try {
            val stamp = TIMESTAMP.format(Instant.ofEpochMilli(now()))
            folder.write(tree, "zhop-auto-$stamp-${UUID.randomUUID()}.json", payload)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!folder.hasAccess(tree)) disableForLostFolder(backup)
            else finish(backup, failure = "Could not write the backup. Check the folder and available space.")
            return@withLock
        }

        // Only prune after a new backup is written and recorded. A pruning failure cannot undo that success.
        val writtenAt = now()
        val cleanupError = try {
            folder.ownedDocuments(tree).dropLast(backup.retentionCount).forEach { folder.remove(tree, it) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "Backup saved, but older backups could not be removed. Check the folder."
        }
        finish(backup, success = writtenAt, failure = cleanupError)
    }

    private suspend fun disableForLostFolder(backup: AutomaticBackupSettings) = withContext(NonCancellable) {
        settings.setAutomaticBackup(backup.copy(
            enabled = false,
            nextRunAtEpochMillis = null,
            lastFailureAtEpochMillis = now(),
            lastFailureReason = "Backup folder access was lost. Choose the folder again.",
        ))
        schedule(null)
    }

    private suspend fun finish(backup: AutomaticBackupSettings, success: Long? = null, failure: String? = null) {
        settings.setAutomaticBackup(backup.copy(
            lastSuccessAtEpochMillis = success ?: backup.lastSuccessAtEpochMillis,
            lastFailureAtEpochMillis = if (failure == null) backup.lastFailureAtEpochMillis else now(),
            lastFailureReason = failure,
            nextRunAtEpochMillis = nextRun(backup.intervalDays),
        ))
    }

    private fun nextRun(days: Int): Long = now() + TimeUnit.DAYS.toMillis(days.toLong())

    private companion object {
        val TIMESTAMP = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
    }
}

internal class BackupSettingsError(message: String) : Exception(message)
