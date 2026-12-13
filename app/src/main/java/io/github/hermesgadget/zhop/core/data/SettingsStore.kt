package io.github.hermesgadget.zhop.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hermesgadget.zhop.core.model.AutomaticBackupSettings
import io.github.hermesgadget.zhop.core.model.BackupSettings
import io.github.hermesgadget.zhop.core.model.LocalTimeWindow
import io.github.hermesgadget.zhop.core.model.MacroPreferences
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.settingsDataStore by preferencesDataStore(name = "zhop_settings")
private val settingsJson = Json { ignoreUnknownKeys = true }
private val spoolPercentRange = 0..100

// Journal only the non-secret second phase alongside the profile commit.
@Serializable
internal data class PendingRestore(
    val id: String,
    val groups: List<PrinterGroup>,
    val settings: BackupSettings?,
    val replaceGroups: Boolean,
)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val amoled: Boolean = false,
    val monitoringEnabled: Boolean = false,
    val keepScreenAwake: Boolean = false,
    val notifyPrintStarted: Boolean = true,
    val notifyPrintFinished: Boolean = true,
    val notifyPrintPaused: Boolean = true,
    val notifyErrors: Boolean = true,
    val notifyStatusMessages: Boolean = false,
    val notifyProgress: Boolean = true,
    val progressNotifyStep: Int = 25,
    val notifyCameraImage: Boolean = true,
    val groups: List<PrinterGroup> = emptyList(),
    val printerNotificationOverrides: Map<String, PrinterNotificationOverrides> = emptyMap(),
    // Null disables the low-spool threshold; zero is a valid threshold.
    val lowSpoolThresholdPercent: Int? = null,
    val customTemperaturePresets: List<TemperaturePreset> = emptyList(),
    val quietHours: LocalTimeWindow? = null,
    val offPeakWindow: LocalTimeWindow? = null,
    val schedulingEnabled: Boolean = false,
    val cameraTemperatureOverlayEnabled: Boolean = false,
    val automaticBackup: AutomaticBackupSettings = AutomaticBackupSettings(),
    val macroPreferences: Map<String, MacroPreferences> = emptyMap(),
)

class SettingsStore internal constructor(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.settingsDataStore)

    private val themeKey = stringPreferencesKey("theme_mode")
    private val dynamicKey = booleanPreferencesKey("dynamic_color")
    private val amoledKey = booleanPreferencesKey("amoled")
    private val monitoringKey = booleanPreferencesKey("monitoring_enabled")
    private val keepAwakeKey = booleanPreferencesKey("keep_screen_awake")
    private val notifyPrintStartedKey = booleanPreferencesKey("notify_print_started")
    private val notifyPrintFinishedKey = booleanPreferencesKey("notify_print_finished")
    private val notifyPrintPausedKey = booleanPreferencesKey("notify_print_paused")
    private val notifyErrorsKey = booleanPreferencesKey("notify_errors")
    private val notifyStatusMessagesKey = booleanPreferencesKey("notify_status_messages")
    private val notifyProgressKey = booleanPreferencesKey("notify_progress")
    private val progressStepKey = intPreferencesKey("progress_notify_step")
    private val notifyCameraKey = booleanPreferencesKey("notify_camera_image")
    private val groupsKey = stringPreferencesKey("printer_groups")
    private val printerNotificationOverridesKey = stringPreferencesKey("printer_notification_overrides")
    private val lowSpoolThresholdKey = intPreferencesKey("low_spool_threshold_percent")
    private val customTemperaturePresetsKey = stringPreferencesKey("custom_temperature_presets")
    private val quietHoursKey = stringPreferencesKey("quiet_hours")
    private val offPeakWindowKey = stringPreferencesKey("off_peak_window")
    private val schedulingEnabledKey = booleanPreferencesKey("scheduling_enabled")
    private val cameraTemperatureOverlayKey = booleanPreferencesKey("camera_temperature_overlay_enabled")
    private val automaticBackupKey = stringPreferencesKey("automatic_backup")
    private val macroPreferencesKey = stringPreferencesKey("macro_preferences")

    val settings: Flow<AppSettings> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { decode(it) }

    // An unavailable store or corrupt group list must not turn into a successful empty backup.
    internal suspend fun backupSnapshot(): AppSettings = decode(dataStore.data.first(), strict = true)

    private fun decode(prefs: Preferences, strict: Boolean = false): AppSettings =
            AppSettings(
                themeMode = ThemeMode.fromStorage(prefs[themeKey]),
                dynamicColor = prefs[dynamicKey] ?: true,
                amoled = prefs[amoledKey] ?: false,
                monitoringEnabled = prefs[monitoringKey] ?: false,
                keepScreenAwake = prefs[keepAwakeKey] ?: false,
                notifyPrintStarted = prefs[notifyPrintStartedKey] ?: true,
                notifyPrintFinished = prefs[notifyPrintFinishedKey] ?: true,
                notifyPrintPaused = prefs[notifyPrintPausedKey] ?: true,
                notifyErrors = prefs[notifyErrorsKey] ?: true,
                notifyStatusMessages = prefs[notifyStatusMessagesKey] ?: false,
                notifyProgress = prefs[notifyProgressKey] ?: true,
                progressNotifyStep = (prefs[progressStepKey] ?: 25).coerceIn(5, 50),
                notifyCameraImage = prefs[notifyCameraKey] ?: true,
                groups = runCatching {
                    settingsJson.decodeFromString<List<PrinterGroup>>(prefs[groupsKey] ?: "[]")
                }.getOrElse { if (strict) throw it else emptyList() },
                printerNotificationOverrides = prefs.decodeSetting<Map<String, PrinterNotificationOverrides>>(
                    printerNotificationOverridesKey,
                ).orEmpty(),
                lowSpoolThresholdPercent = prefs[lowSpoolThresholdKey]?.takeIf { it in spoolPercentRange },
                customTemperaturePresets = prefs.decodeSetting<List<StoredTemperaturePreset>>(customTemperaturePresetsKey)
                    .orEmpty().map { it.toPreset() },
                quietHours = prefs.decodeSetting(quietHoursKey),
                offPeakWindow = prefs.decodeSetting(offPeakWindowKey),
                schedulingEnabled = prefs[schedulingEnabledKey] ?: false,
                cameraTemperatureOverlayEnabled = prefs[cameraTemperatureOverlayKey] ?: false,
                automaticBackup = prefs.decodeSetting(automaticBackupKey) ?: AutomaticBackupSettings(),
                macroPreferences = prefs.decodeSetting<Map<String, MacroPreferences>>(macroPreferencesKey).orEmpty(),
            )

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[themeKey] = mode.storageValue }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[dynamicKey] = enabled }
    }

    suspend fun setAmoled(enabled: Boolean) {
        dataStore.edit { it[amoledKey] = enabled }
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { it[monitoringKey] = enabled }
    }

    suspend fun setKeepScreenAwake(enabled: Boolean) {
        dataStore.edit { it[keepAwakeKey] = enabled }
    }

    suspend fun setNotifyPrintStarted(enabled: Boolean) {
        dataStore.edit { it[notifyPrintStartedKey] = enabled }
    }

    suspend fun setNotifyPrintFinished(enabled: Boolean) {
        dataStore.edit { it[notifyPrintFinishedKey] = enabled }
    }

    suspend fun setNotifyPrintPaused(enabled: Boolean) {
        dataStore.edit { it[notifyPrintPausedKey] = enabled }
    }

    suspend fun setNotifyErrors(enabled: Boolean) {
        dataStore.edit { it[notifyErrorsKey] = enabled }
    }

    suspend fun setNotifyStatusMessages(enabled: Boolean) {
        dataStore.edit { it[notifyStatusMessagesKey] = enabled }
    }

    suspend fun setNotifyProgress(enabled: Boolean) {
        dataStore.edit { it[notifyProgressKey] = enabled }
    }

    suspend fun setProgressNotifyStep(step: Int) {
        dataStore.edit { it[progressStepKey] = step.coerceIn(5, 50) }
    }

    suspend fun setNotifyCameraImage(enabled: Boolean) {
        dataStore.edit { it[notifyCameraKey] = enabled }
    }

    private val restoredKey = stringPreferencesKey("last_restore")

    internal suspend fun restore(request: PendingRestore) {
        dataStore.edit { prefs ->
            if (prefs[restoredKey] == request.id) return@edit
            val groups = if (request.replaceGroups) request.groups else {
                val current = settingsJson.decodeFromString<List<PrinterGroup>>(prefs[groupsKey] ?: "[]")
                val merged = current.associateBy { it.id }.toMutableMap()
                for (group in request.groups) {
                    merged[group.id] = group.copy(printerIds = merged[group.id]?.printerIds.orEmpty() + group.printerIds)
                }
                merged.values.toList()
            }
            prefs[groupsKey] = Json.encodeToString(groups)
            request.settings?.let { backup ->
                prefs[themeKey] = ThemeMode.fromStorage(backup.themeMode).storageValue
                prefs[dynamicKey] = backup.dynamicColor
                prefs[amoledKey] = backup.amoled
                prefs[monitoringKey] = backup.monitoringEnabled
                prefs[keepAwakeKey] = backup.keepScreenAwake
                prefs[notifyPrintStartedKey] = backup.notifyPrintStarted
                prefs[notifyPrintFinishedKey] = backup.notifyPrintFinished
                prefs[notifyPrintPausedKey] = backup.notifyPrintPaused
                prefs[notifyErrorsKey] = backup.notifyErrors
                prefs[notifyStatusMessagesKey] = backup.notifyStatusMessages
                prefs[notifyProgressKey] = backup.notifyProgress
                prefs[progressStepKey] = backup.progressNotifyStep.coerceIn(5, 50)
                prefs[notifyCameraKey] = backup.notifyCameraImage
            }
            prefs[restoredKey] = request.id
        }
    }

    suspend fun setGroups(groups: List<PrinterGroup>) {
        dataStore.edit {
            it[groupsKey] = Json.encodeToString(groups)
        }
    }

    suspend fun setPrinterNotificationOverrides(printerId: String, overrides: PrinterNotificationOverrides?) {
        setPrinterSetting(printerNotificationOverridesKey, printerId, overrides)
    }

    suspend fun setLowSpoolThresholdPercent(percent: Int?) {
        require(percent == null || percent in spoolPercentRange) { "Low-spool threshold must be 0–100 percent" }
        dataStore.edit {
            if (percent == null) it.remove(lowSpoolThresholdKey) else it[lowSpoolThresholdKey] = percent
        }
    }

    suspend fun setCustomTemperaturePresets(presets: List<TemperaturePreset>) {
        setJsonSetting(customTemperaturePresetsKey, presets.map(::StoredTemperaturePreset))
    }

    suspend fun setQuietHours(window: LocalTimeWindow?) {
        setJsonSetting(quietHoursKey, window)
    }

    suspend fun setOffPeakWindow(window: LocalTimeWindow?) {
        setJsonSetting(offPeakWindowKey, window)
    }

    suspend fun setSchedulingEnabled(enabled: Boolean) {
        dataStore.edit { it[schedulingEnabledKey] = enabled }
    }

    suspend fun setCameraTemperatureOverlayEnabled(enabled: Boolean) {
        dataStore.edit { it[cameraTemperatureOverlayKey] = enabled }
    }

    suspend fun setAutomaticBackup(settings: AutomaticBackupSettings) {
        setJsonSetting(automaticBackupKey, settings)
    }

    /** Transform the latest value so a status update need not replace the user's configuration. */
    suspend fun updateAutomaticBackup(transform: (AutomaticBackupSettings) -> AutomaticBackupSettings) {
        dataStore.edit { prefs ->
            val current = prefs.decodeSetting(automaticBackupKey) ?: AutomaticBackupSettings()
            prefs[automaticBackupKey] = settingsJson.encodeToString(transform(current))
        }
    }

    suspend fun setMacroPreferences(printerId: String, preferences: MacroPreferences?) {
        setPrinterSetting(macroPreferencesKey, printerId, preferences)
    }

    private suspend inline fun <reified T : Any> setJsonSetting(key: Preferences.Key<String>, value: T?) {
        dataStore.edit {
            if (value == null) it.remove(key) else it[key] = settingsJson.encodeToString(value)
        }
    }

    private suspend inline fun <reified T : Any> setPrinterSetting(
        key: Preferences.Key<String>,
        printerId: String,
        value: T?,
    ) {
        dataStore.edit { prefs ->
            val current = prefs.decodeSetting<Map<String, T>>(key).orEmpty()
            val updated = if (value == null) current - printerId else current + (printerId to value)
            if (updated.isEmpty()) prefs.remove(key) else prefs[key] = settingsJson.encodeToString(updated)
        }
    }
}

/** Only this feature's payload falls back if its JSON is missing or invalid. */
private inline fun <reified T> Preferences.decodeSetting(key: Preferences.Key<String>): T? {
    val raw = this[key] ?: return null
    return try {
        settingsJson.decodeFromString<T>(raw)
    } catch (_: IllegalArgumentException) {
        null
    }
}

// Keep the runtime TemperaturePreset unchanged; this DTO is only its wire format for DataStore.
@Serializable
private data class StoredTemperaturePreset(
    val id: String,
    val name: String,
    val nozzle: Int,
    val bed: Int,
    val customGcode: String? = null,
) {
    constructor(preset: TemperaturePreset) : this(preset.id, preset.name, preset.nozzle, preset.bed, preset.customGcode)

    fun toPreset(): TemperaturePreset = TemperaturePreset(id, name, nozzle, bed, customGcode)
}
