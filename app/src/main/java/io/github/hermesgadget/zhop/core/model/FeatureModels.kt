package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.Serializable

/** Null means the source did not supply the field; no requirements are inferred. */
@Serializable
data class PrintMetadata(
    val materials: Set<String>? = null,
    val nozzleDiameterMm: Double? = null,
    val nozzleTemperaturesC: Set<Int>? = null,
    val bedTemperatureC: Int? = null,
    val filamentGrams: Double? = null,
    val layerCount: Int? = null,
)

enum class PrintReadiness { UNKNOWN, READY, WARNING, BLOCKED }

@Serializable
data class PrintReadinessResult(
    val status: PrintReadiness = PrintReadiness.UNKNOWN,
    val metadata: PrintMetadata = PrintMetadata(),
    val reasons: List<String> = emptyList(),
)

/** A value in the bundled catalog, keyed externally by normalized HMS code. */
@Serializable
data class HmsCatalogEntry(
    val title: String,
    val likelyCause: String,
    val suggestedAction: String,
    val severity: PrinterMessage.Severity? = null,
    val documentationUrl: String? = null,
)

/** A missing entry preserves an unknown HMS code without inventing an explanation. */
@Serializable
data class HmsExplanation(
    val rawCode: String,
    val module: String? = null,
    val entry: HmsCatalogEntry? = null,
)

/** A daily local-time window, start inclusive and end exclusive. An earlier end wraps midnight. */
@Serializable
data class LocalTimeWindow(val startMinuteOfDay: Int, val endMinuteOfDay: Int) {
    init {
        require(startMinuteOfDay in 0 until 1440 && endMinuteOfDay in 0 until 1440) {
            "Window endpoints must be minutes from 0 to 1439"
        }
        require(startMinuteOfDay != endMinuteOfDay) { "Window endpoints must differ" }
    }
}

enum class PrintScheduleRecurrence { ONCE }

enum class PrintScheduleState { SCHEDULED, WAITING, STARTED, FAILED, CANCELLED, UNCONFIRMED }

/** The resolved instant and original time zone together preserve the selected local time. */
@Serializable
data class PrintSchedule(
    val id: String,
    val printerId: String,
    val fileId: String,
    val requestedAtEpochMillis: Long,
    val requestedZoneId: String,
    val createdAtEpochMillis: Long,
    val filePath: String? = null,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val recurrence: PrintScheduleRecurrence = PrintScheduleRecurrence.ONCE,
    val state: PrintScheduleState = PrintScheduleState.SCHEDULED,
    val lastAttemptAtEpochMillis: Long? = null,
    val lastError: String? = null,
)

enum class MaintenanceDueState { UNKNOWN, NOT_DUE, DUE }

@Serializable
data class MaintenanceServiceEvent(
    val servicedAtEpochMillis: Long,
    val completedPrints: Long,
    val printSeconds: Long,
)

/** Local usage for one maintenance item; driver-owned MaintenanceItem remains authoritative where available. */
@Serializable
data class MaintenanceRecord(
    val printerId: String,
    val itemId: String,
    val completedPrints: Long = 0,
    val printSeconds: Long = 0,
    val intervalPrints: Long? = null,
    val intervalPrintSeconds: Long? = null,
    val dueState: MaintenanceDueState = MaintenanceDueState.UNKNOWN,
    val serviceHistory: List<MaintenanceServiceEvent> = emptyList(),
)

/** Null overrides inherit the corresponding global setting. Muting applies to the whole printer. */
@Serializable
data class PrinterNotificationOverrides(
    val muted: Boolean = false,
    val notifyPrintStarted: Boolean? = null,
    val notifyPrintFinished: Boolean? = null,
    val notifyPrintPaused: Boolean? = null,
    val notifyErrors: Boolean? = null,
    val notifyStatusMessages: Boolean? = null,
    val notifyProgress: Boolean? = null,
    val progressNotifyStep: Int? = null,
    val notifyCameraImage: Boolean? = null,
    val notifyLowSpool: Boolean? = null,
)

/** Lists contain macro names; recent is newest first, and order is the user's preferred order. */
@Serializable
data class MacroPreferences(
    val favourites: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val order: List<String> = emptyList(),
)

@Serializable
data class TimelapsePreferences(
    val enabled: Boolean = false,
    val sampleIntervalSeconds: Int = 10,
    val maxStorageBytes: Long = 1L shl 30,
    val retentionCount: Int = 10,
) {
    init {
        require(sampleIntervalSeconds > 0) { "Sample interval must be positive" }
        require(maxStorageBytes > 0) { "Storage cap must be positive" }
        require(retentionCount > 0) { "Retention count must be positive" }
    }
}

/** Device-local SAF destination and job metadata. Do not include this in exported backups. */
@Serializable
data class AutomaticBackupSettings(
    val enabled: Boolean = false,
    val destinationTreeUri: String? = null,
    val intervalDays: Int = 1,
    val retentionCount: Int = 7,
    val includeSecrets: Boolean = false,
    val lastSuccessAtEpochMillis: Long? = null,
    val lastFailureAtEpochMillis: Long? = null,
    // User-facing reason only; never store raw exceptions, credentials or paths here.
    val lastFailureReason: String? = null,
    val nextRunAtEpochMillis: Long? = null,
) {
    init {
        require(intervalDays > 0) { "Backup interval must be positive" }
        require(retentionCount > 0) { "Retention count must be positive" }
    }
}
