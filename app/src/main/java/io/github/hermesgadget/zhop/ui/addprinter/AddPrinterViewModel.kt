package io.github.hermesgadget.zhop.ui.addprinter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.model.DiscoveredPrinter
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.normalizeBaseUrl
import io.github.hermesgadget.zhop.ui.components.defaultPrinterName
import io.github.hermesgadget.zhop.ui.components.uiSpec
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class AddPrinterState(
    val driver: DriverType = DriverType.MOONRAKER,
    val name: String = "",
    val baseUrl: String = "",
    val serial: String = "",
    val apiKey: String = "",
    val testing: Boolean = false,
    val tested: Boolean = false,
    val probe: ProbeResult? = null,
    val discovered: List<DiscoveredPrinter> = emptyList(),
    val selected: Set<String> = emptySet(),
    val saving: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
)

class AddPrinterViewModel(private val repository: FleetRepository) : ViewModel() {
    var state by mutableStateOf(AddPrinterState())
        private set

    fun setDriver(driver: DriverType) {
        state = state.copy(driver = driver, tested = false, probe = null, discovered = emptyList(), selected = emptySet(), error = null)
    }

    fun setName(value: String) { state = state.copy(name = value) }
    fun setUrl(value: String) { state = state.copy(baseUrl = value, tested = false, probe = null, error = null) }
    fun setSerial(value: String) { state = state.copy(serial = value, tested = false, probe = null, error = null) }
    fun setApiKey(value: String) { state = state.copy(apiKey = value, tested = false, probe = null) }

    fun toggleSelected(id: String) {
        state = state.copy(
            selected = if (id in state.selected) state.selected - id else state.selected + id,
        )
    }

    fun test() {
        val profile = temporaryProfile()
        if (profile.baseUrl.isBlank()) {
            state = state.copy(error = "Enter the printer address")
            return
        }
        val spec = state.driver.uiSpec()
        if (spec.serialField && state.serial.isBlank()) {
            state = state.copy(error = "Enter the printer serial number")
            return
        }
        if (spec.credentialRequired && state.apiKey.isBlank()) {
            state = state.copy(error = "Enter the LAN access code")
            return
        }
        viewModelScope.launch {
            state = state.copy(testing = true, error = null)
            val result = repository.probe(profile, state.apiKey.takeIf { it.isNotBlank() })
            state = state.copy(
                testing = false,
                tested = true,
                probe = result,
                discovered = result.discoveredPrinters,
                selected = if (state.driver == DriverType.BAMBUDDY) result.discoveredPrinters.map { it.externalId }.toSet() else emptySet(),
                error = if (result.ok) null else result.message,
            )
        }
    }

    fun save() {
        val probe = state.probe ?: return
        if (!probe.ok) return
        viewModelScope.launch {
            state = state.copy(saving = true, error = null)
            val key = state.apiKey.takeIf { it.isNotBlank() }
            when (state.driver) {
                DriverType.MOONRAKER, DriverType.BAMBU_LAN -> {
                    val profile = temporaryProfile().copy(
                        name = state.name.ifBlank { probe.name ?: state.driver.defaultPrinterName() },
                    )
                    if (!repository.saveProfile(profile, key)) {
                        state = state.copy(saving = false, error = "Secure storage is unavailable; the printer was not saved.")
                        return@launch
                    }
                }
                DriverType.BAMBUDDY -> {
                    val selected = state.discovered.filter { it.externalId in state.selected }
                    if (selected.isEmpty()) {
                        state = state.copy(saving = false, error = "Select at least one printer")
                        return@launch
                    }
                    val firstOrder = repository.nextSortOrder()
                    val saved = repository.saveProfiles(
                        selected.mapIndexed { index, printer ->
                            PrinterProfile(
                                id = repository.newProfileId(),
                                name = printer.name,
                                driver = DriverType.BAMBUDDY,
                                baseUrl = normalizeBaseUrl(state.baseUrl),
                                driverOptions = printer.driverOptions,
                                sortOrder = firstOrder + index,
                            )
                        },
                        key,
                    )
                    if (!saved) {
                        state = state.copy(saving = false, error = "Secure storage is unavailable; no printers were saved.")
                        return@launch
                    }
                }
            }
            state = state.copy(saving = false, saved = true)
        }
    }

    private fun temporaryProfile(): PrinterProfile = PrinterProfile(
        id = repository.newProfileId(),
        name = state.name.ifBlank { state.driver.defaultPrinterName() },
        driver = state.driver,
        baseUrl = normalizeBaseUrl(state.baseUrl),
        driverOptions = if (state.driver.uiSpec().serialField) {
            buildJsonObject { put("serial", state.serial.trim()) }
        } else {
            kotlinx.serialization.json.JsonObject(emptyMap())
        },
        sortOrder = repository.nextSortOrder(),
    )
}
