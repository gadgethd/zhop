package io.github.hermesgadget.zhop.core.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.model.BackupSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val WORK = "zhop-automatic-local-backup"

internal object AutomaticBackups {
    // The scheduler uses only application-scoped dependencies. Share its lock across UI and worker.
    @SuppressLint("StaticFieldLeak")
    @Volatile private var instance: BackupScheduler? = null

    fun get(context: Context): BackupScheduler = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext as ZhopApplication).also { instance = it }
    }

    private fun create(app: ZhopApplication): BackupScheduler {
        val container = app.container
        return BackupScheduler(
            settings = container.settingsStore,
            folder = SafBackupFolder(app),
            schedule = { days ->
                val workManager = WorkManager.getInstance(app)
                if (days == null) {
                    workManager.cancelUniqueWork(WORK).await()
                } else {
                    val request = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(days.toLong(), TimeUnit.DAYS)
                        .setInitialDelay(days.toLong(), TimeUnit.DAYS)
                        .build()
                    workManager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request).await()
                }
            },
            export = { settings, includeSecrets ->
                exportAutomaticBackup(container.repository, container.profileStore, settings, includeSecrets)
            },
        )
    }
}

class AutomaticBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            AutomaticBackups.get(applicationContext).run()
            Result.success() // A reported write failure is tried again at the regular interval.
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Settings storage may itself be unavailable. Do not log credentials or a provider URI.
            Result.retry()
        }
    }
}

internal suspend fun exportAutomaticBackup(
    repository: FleetRepository,
    profileStore: ProfileStore,
    settings: AppSettings,
    includeSecrets: Boolean,
): String {
    // A background launch can reach the worker before the repository loads its persisted profiles.
    // Wait for a committed view, rather than successfully rotating a good backup out with an empty one.
    withTimeoutOrNull(30_000L) { repository.profiles.first { it == profileStore.load().profiles } }
        ?: throw IOException()
    return repository.exportBackup(
        groups = settings.groups,
        settings = BackupSettings(
            themeMode = settings.themeMode.storageValue,
            dynamicColor = settings.dynamicColor,
            amoled = settings.amoled,
            monitoringEnabled = settings.monitoringEnabled,
            keepScreenAwake = settings.keepScreenAwake,
            notifyPrintStarted = settings.notifyPrintStarted,
            notifyPrintFinished = settings.notifyPrintFinished,
            notifyPrintPaused = settings.notifyPrintPaused,
            notifyErrors = settings.notifyErrors,
            notifyStatusMessages = settings.notifyStatusMessages,
            notifyProgress = settings.notifyProgress,
            progressNotifyStep = settings.progressNotifyStep,
            notifyCameraImage = settings.notifyCameraImage,
        ),
        includeSecrets = includeSecrets,
    )
}
