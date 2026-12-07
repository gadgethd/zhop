package io.github.hermesgadget.zhop.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.data.SettingsStore
import io.github.hermesgadget.zhop.core.data.ThemeMode
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.BackupSettings
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import io.github.hermesgadget.zhop.core.model.PrinterGroup
import io.github.hermesgadget.zhop.core.model.CardSize
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterNotificationOverrides
import io.github.hermesgadget.zhop.core.model.normalizeBaseUrl
import io.github.hermesgadget.zhop.widget.WidgetPublisher
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: FleetRepository,
    private val settingsStore: SettingsStore,
    private val widgetPublisher: WidgetPublisher,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val profiles: StateFlow<List<PrinterProfile>> = repository.profiles

    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage

    fun exportBackup(includeSecrets: Boolean): String {
        val current = settings.value
        return repository.exportBackup(
            groups = current.groups,
            settings = BackupSettings(
                themeMode = current.themeMode.storageValue,
                dynamicColor = current.dynamicColor,
                amoled = current.amoled,
                monitoringEnabled = current.monitoringEnabled,
                keepScreenAwake = current.keepScreenAwake,
                notifyPrintStarted = current.notifyPrintStarted,
                notifyPrintFinished = current.notifyPrintFinished,
                notifyPrintPaused = current.notifyPrintPaused,
                notifyErrors = current.notifyErrors,
                notifyStatusMessages = current.notifyStatusMessages,
                notifyProgress = current.notifyProgress,
                progressNotifyStep = current.progressNotifyStep,
                notifyCameraImage = current.notifyCameraImage,
            ),
            includeSecrets = includeSecrets,
        )
    }

    fun importBackup(raw: String) {
        viewModelScope.launch {
            val result = repository.importBackup(raw)
            if (result.error != null) {
                _backupMessage.value = result.error
                return@launch
            }
            result.settings?.let { backup ->
                settingsStore.setThemeMode(ThemeMode.fromStorage(backup.themeMode))
                settingsStore.setDynamicColor(backup.dynamicColor)
                settingsStore.setAmoled(backup.amoled)
                settingsStore.setMonitoringEnabled(backup.monitoringEnabled)
                settingsStore.setKeepScreenAwake(backup.keepScreenAwake)
                settingsStore.setNotifyPrintStarted(backup.notifyPrintStarted)
                settingsStore.setNotifyPrintFinished(backup.notifyPrintFinished)
                settingsStore.setNotifyPrintPaused(backup.notifyPrintPaused)
                settingsStore.setNotifyErrors(backup.notifyErrors)
                settingsStore.setNotifyStatusMessages(backup.notifyStatusMessages)
                settingsStore.setNotifyProgress(backup.notifyProgress)
                settingsStore.setProgressNotifyStep(backup.progressNotifyStep)
                settingsStore.setNotifyCameraImage(backup.notifyCameraImage)
            }
            settingsStore.setGroups(result.groupList)
            widgetPublisher.updateTheme(
                result.settings?.themeMode ?: settings.value.themeMode.storageValue,
                result.settings?.amoled ?: settings.value.amoled,
            )
            _backupMessage.value = "Imported ${result.imported} printers and ${result.groups} groups."
        }
    }

    fun clearBackupMessage() {
        _backupMessage.value = null
    }

    fun reportMessage(message: String) {
        _backupMessage.value = message
    }

    fun hasSecret(id: String): Boolean = repository.hasSecret(id)

    fun clearSecret(id: String) {
        viewModelScope.launch {
            if (!repository.clearSecret(id)) {
                _backupMessage.value = "Secure storage is unavailable; the saved key could not be cleared."
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsStore.setThemeMode(mode)
            widgetPublisher.updateTheme(mode.storageValue, settings.value.amoled)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setDynamicColor(enabled)
            widgetPublisher.updateAll()
        }
    }

    fun setAmoled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAmoled(enabled)
            widgetPublisher.updateTheme(settings.value.themeMode.storageValue, enabled)
        }
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setMonitoringEnabled(enabled) }
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setKeepScreenAwake(enabled) }
    }

    fun setNotifyPrintStarted(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyPrintStarted(enabled) }
    }

    fun setNotifyPrintFinished(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyPrintFinished(enabled) }
    }

    fun setNotifyPrintPaused(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyPrintPaused(enabled) }
    }

    fun setNotifyErrors(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyErrors(enabled) }
    }

    fun setNotifyStatusMessages(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyStatusMessages(enabled) }
    }

    fun setNotifyProgress(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyProgress(enabled) }
    }

    fun setProgressNotifyStep(step: Int) {
        viewModelScope.launch { settingsStore.setProgressNotifyStep(step) }
    }

    fun setNotifyCameraImage(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNotifyCameraImage(enabled) }
    }

    fun setCameraTemperatureOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setCameraTemperatureOverlayEnabled(enabled) }
    }

    fun setPrinterNotificationOverrides(printerId: String, overrides: PrinterNotificationOverrides?) {
        viewModelScope.launch { settingsStore.setPrinterNotificationOverrides(printerId, overrides) }
    }

    fun setLowSpoolThresholdPercent(percent: Int?) {
        viewModelScope.launch { settingsStore.setLowSpoolThresholdPercent(percent) }
    }

    fun movePrinter(id: String, delta: Int) {
        val ordered = profiles.value.sortedBy { it.sortOrder }
        val index = ordered.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in ordered.indices) return
        val reordered = ordered.toMutableList().apply { add(target, removeAt(index)) }
        viewModelScope.launch {
            repository.updateProfiles(
                reordered.mapIndexed { order, profile -> profile.copy(sortOrder = order) },
            )
        }
    }

    fun addGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val group = PrinterGroup(id = "group-${UUID.randomUUID()}", name = trimmed)
        saveGroups(settings.value.groups + group)
    }

    fun updateGroup(group: PrinterGroup) {
        saveGroups(settings.value.groups.map { if (it.id == group.id) group else it })
    }

    fun deleteGroup(id: String) {
        saveGroups(settings.value.groups.filterNot { it.id == id })
    }

    private fun saveGroups(groups: List<PrinterGroup>) {
        viewModelScope.launch { settingsStore.setGroups(groups) }
    }

    fun updatePrinter(
        profile: PrinterProfile,
        name: String,
        baseUrl: String,
        serial: String = profile.driverOptions["serial"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        apiKey: String?,
        cardSize: CardSize = profile.cardSize,
    ) {
        val trimmedName = name.trim()
        val trimmedUrl = normalizeBaseUrl(baseUrl)
        if (trimmedName.isEmpty() || trimmedUrl.isEmpty()) return
        viewModelScope.launch {
            val saved = repository.saveProfile(
                profile.copy(
                    name = trimmedName,
                    baseUrl = trimmedUrl,
                    driverOptions = if (profile.driver == DriverType.BAMBU_LAN) {
                        buildJsonObject { put("serial", serial.trim()) }
                    } else {
                        profile.driverOptions
                    },
                    cardSize = cardSize,
                ),
                apiKey?.takeIf { it.isNotBlank() },
            )
            if (!saved) _backupMessage.value = "Secure storage is unavailable; the printer changes were not saved."
        }
    }

    fun removePrinter(id: String) {
        viewModelScope.launch {
            repository.removeProfile(id)
            val updated = settings.value.groups.map { group ->
                if (id in group.printerIds) group.copy(printerIds = group.printerIds - id) else group
            }
            settingsStore.setGroups(updated)
        }
    }
}
