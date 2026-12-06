package io.github.hermesgadget.zhop.widget

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class WidgetPrinter(
    val id: String,
    val name: String,
    val state: String = PrinterState.OFFLINE.name,
    val connection: String = ConnectionStatus.OFFLINE.name,
    val progress: Int? = null,
    val fileName: String? = null,
    val nozzle: Int? = null,
    val bed: Int? = null,
    val remainingSeconds: Long? = null,
    val layer: Int? = null,
    val totalLayers: Int? = null,
    val elapsedSeconds: Long? = null,
    val filamentGrams: Float? = null,
    val speedPercent: Int? = null,
    val accentArgb: Long? = null,
    val updatedAt: Long = 0L,
) {
    val printerState: PrinterState
        get() = runCatching { PrinterState.valueOf(state) }.getOrDefault(PrinterState.UNKNOWN)

    val isActive: Boolean
        get() = printerState == PrinterState.PRINTING ||
            printerState == PrinterState.PAUSED ||
            printerState == PrinterState.PREPARING
}

@Serializable
data class WidgetState(
    val printers: List<WidgetPrinter> = emptyList(),
    val updatedAt: Long = 0L,
) {
    fun active(): WidgetPrinter? = activePrinters().firstOrNull()

    /**
     * All jobs that should be visible in the active-print widget. Prefer
     * running jobs, then jobs that are preparing, then paused jobs. A fleet
     * can have more than one Bambu printing at once, so the widget must not
     * hide the second job behind [firstOrNull].
     */
    fun activePrinters(): List<WidgetPrinter> = buildList {
        addAll(printers.filter { it.printerState == PrinterState.PRINTING })
        addAll(printers.filter { it.printerState == PrinterState.PREPARING })
        addAll(printers.filter { it.printerState == PrinterState.PAUSED })
    }.distinctBy { it.id }

    fun idleCount(): Int = printers.count {
        it.printerState == PrinterState.IDLE ||
            it.printerState == PrinterState.FINISHED
    }

    fun printingCount(): Int = printers.count {
        it.printerState == PrinterState.PRINTING ||
            it.printerState == PrinterState.PREPARING
    }

    companion object {
        fun from(
            profiles: List<PrinterProfile>,
            snapshots: Map<String, PrinterSnapshot>,
        ): WidgetState {
            val rows = profiles
                .filter { it.visible }
                .sortedBy { it.sortOrder }
                .map { profile ->
                    val snapshot = snapshots[profile.id]
                    val job = snapshot?.job
                    WidgetPrinter(
                        id = profile.id,
                        name = profile.name,
                        state = (snapshot?.state ?: PrinterState.UNKNOWN).name,
                        connection = (snapshot?.connection ?: ConnectionStatus.CONNECTING).name,
                        progress = job?.progress?.let { (it * 100).toInt().coerceIn(0, 100) },
                        fileName = job?.displayName?.takeIf { it.isNotBlank() }
                            ?: job?.filename?.takeIf { it.isNotBlank() },
                        nozzle = snapshot?.temperatures?.firstOrNull {
                            it.label.equals("Nozzle", ignoreCase = true)
                        }?.current?.toInt(),
                        bed = snapshot?.temperatures?.firstOrNull {
                            it.label.equals("Bed", ignoreCase = true)
                        }?.current?.toInt(),
                        remainingSeconds = job?.remainingSeconds,
                        layer = job?.layer,
                        totalLayers = job?.totalLayers,
                        elapsedSeconds = job?.elapsedSeconds,
                        filamentGrams = job?.filamentUsedGrams,
                        speedPercent = snapshot?.speedPercent,
                        accentArgb = profile.accentArgb,
                        updatedAt = snapshot?.updatedAt ?: 0L,
                    )
                }
            return WidgetState(rows, System.currentTimeMillis())
        }
    }
}


class WidgetStateStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): WidgetState {
        val raw = prefs.getString(KEY_STATE, null) ?: return WidgetState()
        return runCatching { json.decodeFromString<WidgetState>(raw) }.getOrDefault(WidgetState())
    }

    fun write(state: WidgetState) {
        prefs.edit { putString(KEY_STATE, json.encodeToString(state)) }
    }

    fun readThemeMode(): String? = prefs.getString(KEY_THEME_MODE, null)

    fun readAmoled(): Boolean = prefs.getBoolean(KEY_AMOLED, false)

    fun writeTheme(mode: String, amoled: Boolean) {
        prefs.edit {
            putString(KEY_THEME_MODE, mode)
            putBoolean(KEY_AMOLED, amoled)
        }
    }

    private companion object {
        const val PREFS_NAME = "zhop_widget_state"
        const val KEY_STATE = "state"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_AMOLED = "amoled"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

/**
 * Writes the compact widget payload and asks Glance to redraw. Widgets are
 * refreshed from the monitor service while it is running and from the app while
 * it is open; the write is throttled because a redraw is much more expensive
 * than a cache update.
 */
class WidgetPublisher(context: Context) {
    private val appContext = context.applicationContext
    private val store = WidgetStateStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var lastUpdate = 0L
    private var pendingUpdate: Job? = null

    suspend fun publish(state: WidgetState, force: Boolean = false) {
        val previous = store.read()
        // A new printer or a job start/finish is worth a redraw immediately;
        // progress-only changes can wait for the throttle.
        val previousJobState = previous.printers.map { it.id to it.printerState }
        val nextJobState = state.printers.map { it.id to it.printerState }
        val stateChange = previousJobState != nextJobState
        store.write(state)
        val now = SystemClock.elapsedRealtime()
        val updateNow = synchronized(lock) {
            if (force || stateChange || now - lastUpdate >= UPDATE_INTERVAL_MS) {
                pendingUpdate?.cancel()
                pendingUpdate = null
                lastUpdate = now
                true
            } else {
                // Keep the newest state. If a quick burst of snapshots arrives
                // inside the throttle window, the old code could skip every
                // redraw and leave the widget showing the previous job until
                // Android's 30-minute update. Schedule one trailing redraw.
                if (pendingUpdate == null) {
                    val waitMs = UPDATE_INTERVAL_MS - (now - lastUpdate)
                    pendingUpdate = scope.launch {
                        delay(waitMs)
                        synchronized(lock) {
                            lastUpdate = SystemClock.elapsedRealtime()
                            pendingUpdate = null
                        }
                        updateAll()
                    }
                }
                false
            }
        }
        if (updateNow) updateAll()
    }

    suspend fun updateAll() {
        runCatching { ZhopWidget().updateAll(appContext) }
        runCatching { PrinterWidget().updateAll(appContext) }
        runCatching { ActivePrintWidget().updateAll(appContext) }
    }

    suspend fun updateTheme(mode: String, amoled: Boolean) {
        store.writeTheme(mode, amoled)
        updateAll()
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 10_000L
    }
}
