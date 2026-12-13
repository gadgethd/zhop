package io.github.hermesgadget.zhop.service

import android.annotation.SuppressLint
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.data.failureMessage
import io.github.hermesgadget.zhop.core.data.valueOrNull
import io.github.hermesgadget.zhop.core.maintenance.MaintenanceStore
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.schedule.*
import io.github.hermesgadget.zhop.ui.hasLanPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private val Context.scheduleData by preferencesDataStore("zhop_print_schedules")
private val Context.maintenanceData by preferencesDataStore("zhop_maintenance_ledger")
private const val TOKEN = "schedule_token"

internal class ScheduledPrinting private constructor(private val context: Context) {
    private val container get() = (context as ZhopApplication).container
    private val api = ScheduledPrinterApi()
    val settings get() = container.settingsStore
    val maintenance = MaintenanceStore(context.maintenanceData)
    val scheduler = PrintScheduler(
        ScheduleStore(context.scheduleData),
        enqueue = { token, at ->
            val request = OneTimeWorkRequestBuilder<ScheduledPrintWorker>()
                .setInputData(workDataOf(TOKEN to token))
                .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueue(request).await()
        },
        enabled = { settings.settings.first().schedulingEnabled },
        prepare = prepare@{ job ->
            val id = job.schedule.printerId
            val target = resolve(id) ?: return@prepare null
            val dispatch = api.prepare(target.profile, target.key, job) ?: return@prepare null
            // Re-read after preflight: removal, re-pairing or key changes invalidate this attempt.
            if (resolve(id) != target) return@prepare null
            suspend { dispatch() }
        },
    )

    val cancellations = ScheduleCancellations(CoroutineScope(SupervisorJob() + Dispatchers.IO), scheduler::cancel)

    suspend fun files(profile: PrinterProfile): List<ScheduleFile> {
        val target = resolve(profile.id) ?: error(context.getString(R.string.service_printer_unavailable))
        check(target.profile.scheduleTarget() == profile.scheduleTarget())
        return api.files(target.profile, target.key)
    }

    suspend fun refreshMaintenance(profile: PrinterProfile, markDone: Boolean = false) {
        val target = resolve(profile.id) ?: error(context.getString(R.string.service_printer_unavailable))
        val fingerprint = profile.scheduleTarget()
        check(target.profile.driver == DriverType.MOONRAKER && target.profile.scheduleTarget() == fingerprint)
        val at = System.currentTimeMillis()
        val usage = api.usage(target.profile, target.key, at)
        check(resolve(profile.id) == target)
        if (markDone) maintenance.markDone(profile.id, fingerprint, usage, at)
        else maintenance.refresh(profile.id, fingerprint, usage, at)
    }

    private class Target(val profile: PrinterProfile, val key: String?, val reference: String?) {
        override fun equals(other: Any?) = other is Target && profile == other.profile && reference == other.reference && key == other.key
        override fun hashCode() = profile.hashCode()
    }

    private suspend fun resolve(id: String): Target? = withContext(Dispatchers.IO) {
        if (!hasLanPermission(context)) return@withContext null
        val fleet = container.profileStore.load()
        val profile = fleet.profiles.find { it.id == id && it.driver.supportsSchedule() } ?: return@withContext null
        val reference = fleet.credentialRefs[id]
        val key = container.secretStore.read(id, reference)
        check(key.failureMessage == null)
        Target(profile, key.valueOrNull, reference)
    }

    companion object {
        // The singleton deliberately holds only applicationContext; this is process-scoped, not an Activity leak.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: ScheduledPrinting? = null
        fun get(context: Context): ScheduledPrinting = instance ?: synchronized(this) {
            instance ?: ScheduledPrinting(context.applicationContext).also { instance = it }
        }
    }
}

class ScheduledPrintWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val token = inputData.getString(TOKEN) ?: return Result.failure()
        return try {
            when (ScheduledPrinting.get(applicationContext).scheduler.run(token, runAttemptCount)) {
                Execution.RETRY -> Result.retry()
                Execution.DONE -> Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
