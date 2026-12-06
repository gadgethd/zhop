package io.github.hermesgadget.zhop.core.notifications

import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus

/** Events Zhop can raise locally. There is no remote push path. */
enum class NotificationEvent {
    STARTED, PAUSED, RESUMED, FINISHED, ERROR, STATUS, PROGRESS, LOW_SPOOL
}

/**
 * Effective notification settings for one printer. Null overrides inherit the
 * global value; [muted] is resolved separately and wins over every event.
 */
data class ResolvedNotificationSettings(
    val muted: Boolean = false,
    val printStarted: Boolean = true,
    val printFinished: Boolean = true,
    val printPaused: Boolean = true,
    val errors: Boolean = true,
    val statusMessages: Boolean = false,
    val progress: Boolean = true,
    val progressStep: Int = 25,
    val cameraImage: Boolean = true,
    val lowSpool: Boolean = true,
    val lowSpoolThresholdPercent: Int? = null,
) {
    val lowSpoolEnabled: Boolean get() = !muted && lowSpool && lowSpoolThresholdPercent != null

    fun allows(event: NotificationEvent): Boolean {
        if (muted) return false
        return when (event) {
            NotificationEvent.STARTED -> printStarted
            NotificationEvent.PAUSED, NotificationEvent.RESUMED -> printPaused
            NotificationEvent.FINISHED -> printFinished
            NotificationEvent.ERROR -> errors
            NotificationEvent.STATUS -> statusMessages
            NotificationEvent.PROGRESS -> progress
            NotificationEvent.LOW_SPOOL -> lowSpoolEnabled
        }
    }
}

/** Android-level delivery state, kept separate from user intent. */
data class NotificationAvailability(
    val permissionGranted: Boolean,
    val notificationsEnabled: Boolean,
) {
    val canPost: Boolean get() = permissionGranted && notificationsEnabled
}

data class ProgressAlert(val percent: Int, val bucket: Int)

enum class LowSpoolSource { AMS, SPOOLMAN }

/** A single spool reading. A null percentage is unknown, never zero. */
data class LowSpoolReading(
    val trayKey: String,
    val label: String,
    val material: String?,
    val remainingPercent: Int?,
    val source: LowSpoolSource,
)

data class LowSpoolAlert(
    val printerId: String,
    val trayKey: String,
    val label: String,
    val material: String?,
    val percent: Int,
    val threshold: Int,
)

enum class LowSpoolOutcome {
    /** No threshold, or notifications are muted/disabled. */
    DISABLED,

    /** Readings exist but none report a usable percentage. */
    UNKNOWN,

    /** At least one percentage is known and all known spools are above the threshold. */
    CLEAR,

    /** New low-spool alerts should be posted. */
    ALERT,

    /** Low, but this printer/tray/threshold was already alerted. */
    ALREADY_NOTIFIED,
}

data class LowSpoolDecision(
    val outcome: LowSpoolOutcome,
    val alerts: List<LowSpoolAlert> = emptyList(),
    val unknown: List<String> = emptyList(),
)

/**
 * Pure notification decisions for the background monitor. All state is keyed
 * by printer so repeated status polls cannot raise the same alert twice.
 *
 * This class performs no Android calls and has no clock dependency; callers
 * supply the local minute for quiet hours and the current snapshot.
 */
class NotificationPolicy {
    private val progressBuckets = mutableMapOf<String, Int>()
    private val lowSpoolThresholds = mutableMapOf<String, Int>()
    private val lowSpoolNotified = mutableSetOf<LowSpoolKey>()

    fun resolve(global: AppSettings, overrides: PrinterNotificationOverrides?): ResolvedNotificationSettings {
        val step = overrides?.progressNotifyStep ?: global.progressNotifyStep
        return ResolvedNotificationSettings(
            muted = overrides?.muted == true,
            printStarted = overrides?.notifyPrintStarted ?: global.notifyPrintStarted,
            printFinished = overrides?.notifyPrintFinished ?: global.notifyPrintFinished,
            printPaused = overrides?.notifyPrintPaused ?: global.notifyPrintPaused,
            errors = overrides?.notifyErrors ?: global.notifyErrors,
            statusMessages = overrides?.notifyStatusMessages ?: global.notifyStatusMessages,
            progress = overrides?.notifyProgress ?: global.notifyProgress,
            progressStep = step.coerceIn(MIN_PROGRESS_STEP, MAX_PROGRESS_STEP),
            cameraImage = overrides?.notifyCameraImage ?: global.notifyCameraImage,
            lowSpool = overrides?.notifyLowSpool ?: true,
            lowSpoolThresholdPercent = global.lowSpoolThresholdPercent?.takeIf { it in PERCENT_RANGE },
        )
    }

    /**
     * Whether an event may be delivered. Permission/notification-channel state
     * is checked first, then user intent, then quiet hours. Errors are the one
     * exception to quiet hours: a failed print still needs attention.
     */
    fun shouldPost(
        event: NotificationEvent,
        resolved: ResolvedNotificationSettings,
        availability: NotificationAvailability,
        quietHours: Boolean = false,
    ): Boolean {
        if (!availability.canPost) return false
        if (!resolved.allows(event)) return false
        if (quietHours && event != NotificationEvent.ERROR) return false
        return true
    }

    fun isQuietHours(window: LocalTimeWindow?, minuteOfDay: Int): Boolean {
        if (window == null) return false
        val minute = minuteOfDay.coerceIn(0, 1439)
        val start = window.startMinuteOfDay
        val end = window.endMinuteOfDay
        return if (start < end) {
            minute >= start && minute < end
        } else {
            minute >= start || minute < end
        }
    }

    /**
     * Returns an alert only when a new progress bucket is crossed. The first
     * observation establishes the baseline, so restarting the monitor during
     * a print does not immediately notify.
     */
    fun progressAlert(
        printerId: String,
        progressPercent: Int,
        resolved: ResolvedNotificationSettings,
    ): ProgressAlert? {
        synchronized(this) {
            val percent = progressPercent.coerceIn(0, 99)
            val step = resolved.progressStep.coerceIn(MIN_PROGRESS_STEP, MAX_PROGRESS_STEP)
            val bucket = percent / step * step
            val previous = progressBuckets.put(printerId, bucket)
            if (!resolved.allows(NotificationEvent.PROGRESS)) return null
            if (previous == null || bucket <= previous || bucket < step || bucket >= 100) return null
            return ProgressAlert(percent = percent, bucket = bucket)
        }
    }

    fun resetProgress(printerId: String) {
        synchronized(this) { progressBuckets.remove(printerId) }
    }

    /**
     * AMS is the loaded-spool source. Spoolman is only consulted when AMS
     * reports no usable percentage, and its gram-only readings remain unknown:
     * a percentage is never invented from remaining weight.
     */
    fun readings(snapshot: PrinterSnapshot, spoolman: SpoolmanStatus? = null): List<LowSpoolReading> {
        val ams = snapshot.ams.flatMap { unit ->
            unit.trays.asSequence().filter { it.exists }.map { tray ->
                LowSpoolReading(
                    trayKey = "ams:${unit.id}:${tray.id}",
                    label = trayLabel(unit.id, tray.id),
                    material = tray.material?.takeIf { it.isNotBlank() },
                    remainingPercent = tray.remainingPercent?.takeIf { it in PERCENT_RANGE },
                    source = LowSpoolSource.AMS,
                )
            }
        }.toList()
        if (ams.any { it.remainingPercent != null }) return ams

        val inventory = spoolman
            ?.takeIf { it.enabled && it.connected }
            ?.spools
            .orEmpty()
            .map { spool ->
                LowSpoolReading(
                    trayKey = "spoolman:${spool.id}",
                    label = spool.name,
                    material = spool.material?.takeIf { it.isNotBlank() },
                    // Spoolman's read-only model exposes remaining grams, not a
                    // percentage; keep it unknown rather than guessing.
                    remainingPercent = null,
                    source = LowSpoolSource.SPOOLMAN,
                )
            }
        return ams + inventory
    }

    /**
     * Deduplicated low-spool decision. The key is printer/tray/threshold, so a
     * status poll every second still produces one alert per drop. A tray that
     * rises above the threshold, or is seen at a different threshold, becomes
     * eligible again; an unknown or missing tray keeps its key so a flapping
     * sensor cannot spam.
     */
    @Synchronized
    fun evaluateLowSpool(
        printerId: String,
        readings: List<LowSpoolReading>,
        resolved: ResolvedNotificationSettings,
    ): LowSpoolDecision {
        if (!resolved.lowSpoolEnabled) return LowSpoolDecision(LowSpoolOutcome.DISABLED)
        val threshold = resolved.lowSpoolThresholdPercent ?: return LowSpoolDecision(LowSpoolOutcome.DISABLED)

        val previousThreshold = lowSpoolThresholds.put(printerId, threshold)
        if (previousThreshold != null && previousThreshold != threshold) {
            lowSpoolNotified.removeAll { it.printerId == printerId }
        }
        if (readings.isEmpty()) {
            return LowSpoolDecision(LowSpoolOutcome.UNKNOWN)
        }

        val known = readings.filter { it.remainingPercent != null }
        val unknown = readings.filter { it.remainingPercent == null }.map { it.label }
        if (known.isEmpty()) {
            return LowSpoolDecision(LowSpoolOutcome.UNKNOWN, unknown = unknown)
        }

        // Only a reading back above the threshold re-arms an alert. A tray that
        // disappears or turns unknown keeps its key so a flapping sensor cannot
        // spam; replacing the spool with a full one clears it naturally.
        val above = known.filter { it.remainingPercent!! > threshold }.map { it.trayKey }.toSet()
        lowSpoolNotified.removeAll { key ->
            key.printerId == printerId && key.threshold == threshold && key.trayKey in above
        }

        val low = known.filter { it.remainingPercent!! <= threshold }
        if (low.isEmpty()) {
            return LowSpoolDecision(LowSpoolOutcome.CLEAR, unknown = unknown)
        }

        val fresh = low.filter { reading ->
            LowSpoolKey(printerId, reading.trayKey, threshold) !in lowSpoolNotified
        }
        low.forEach { reading ->
            lowSpoolNotified += LowSpoolKey(printerId, reading.trayKey, threshold)
        }
        if (fresh.isEmpty()) {
            return LowSpoolDecision(LowSpoolOutcome.ALREADY_NOTIFIED, unknown = unknown)
        }
        return LowSpoolDecision(
            outcome = LowSpoolOutcome.ALERT,
            alerts = fresh.map { reading ->
                LowSpoolAlert(
                    printerId = printerId,
                    trayKey = reading.trayKey,
                    label = reading.label,
                    material = reading.material,
                    percent = reading.remainingPercent!!,
                    threshold = threshold,
                )
            },
            unknown = unknown,
        )
    }

    /** Forget per-printer state, for example when a printer is removed. */
    fun reset(printerId: String) {
        progressBuckets.remove(printerId)
        lowSpoolThresholds.remove(printerId)
        lowSpoolNotified.removeAll { it.printerId == printerId }
    }

    private fun trayLabel(unitId: Int, trayId: Int): String =
        if (unitId < 0) "External spool" else "AMS ${unitId + 1} · Tray ${trayId + 1}"

    private data class LowSpoolKey(val printerId: String, val trayKey: String, val threshold: Int)

    private companion object {
        const val MIN_PROGRESS_STEP = 5
        const val MAX_PROGRESS_STEP = 50
        val PERCENT_RANGE = 0..100
    }
}
