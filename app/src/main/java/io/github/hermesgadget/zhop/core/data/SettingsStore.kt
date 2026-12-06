package io.github.hermesgadget.zhop.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore by preferencesDataStore(name = "zhop_settings")
private val settingsJson = Json { ignoreUnknownKeys = true }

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
)

class SettingsStore(private val context: Context) {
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

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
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
                }.getOrDefault(emptyList()),
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[themeKey] = mode.storageValue }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[dynamicKey] = enabled }
    }

    suspend fun setAmoled(enabled: Boolean) {
        context.settingsDataStore.edit { it[amoledKey] = enabled }
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[monitoringKey] = enabled }
    }

    suspend fun setKeepScreenAwake(enabled: Boolean) {
        context.settingsDataStore.edit { it[keepAwakeKey] = enabled }
    }

    suspend fun setNotifyPrintStarted(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyPrintStartedKey] = enabled }
    }

    suspend fun setNotifyPrintFinished(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyPrintFinishedKey] = enabled }
    }

    suspend fun setNotifyPrintPaused(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyPrintPausedKey] = enabled }
    }

    suspend fun setNotifyErrors(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyErrorsKey] = enabled }
    }

    suspend fun setNotifyStatusMessages(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyStatusMessagesKey] = enabled }
    }

    suspend fun setNotifyProgress(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyProgressKey] = enabled }
    }

    suspend fun setProgressNotifyStep(step: Int) {
        context.settingsDataStore.edit { it[progressStepKey] = step.coerceIn(5, 50) }
    }

    suspend fun setNotifyCameraImage(enabled: Boolean) {
        context.settingsDataStore.edit { it[notifyCameraKey] = enabled }
    }

    suspend fun setGroups(groups: List<PrinterGroup>) {
        context.settingsDataStore.edit {
            it[groupsKey] = Json.encodeToString(groups)
        }
    }
}
