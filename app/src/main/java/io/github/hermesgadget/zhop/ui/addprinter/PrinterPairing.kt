package io.github.hermesgadget.zhop.ui.addprinter

import io.github.hermesgadget.zhop.core.model.DiscoveredPrinter
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.normalizeBaseUrl
import io.github.hermesgadget.zhop.ui.components.defaultPrinterName
import io.github.hermesgadget.zhop.ui.components.uiSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class AddPrinterState(
    val driver: DriverType = DriverType.MOONRAKER,
    val name: String = "",
    val baseUrl: String = "",
    val serial: String = "",
    val apiKey: String = "",
    val testing: Boolean = false,
    val probe: ProbeResult? = null,
    val discovered: List<DiscoveredPrinter> = emptyList(),
    val selected: Set<String> = emptySet(),
    val saving: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
) {
    val canSave: Boolean
        get() = probe?.ok == true && !testing && !saving && !saved &&
            (!driver.uiSpec().discoverySupported || selected.isNotEmpty())
}

/** Main-thread state. Neither the draft key nor its verification is saved to a Bundle. */
internal class PrinterPairing(
    private val scope: CoroutineScope,
    private val probeConnection: suspend (PrinterProfile, String?) -> ProbeResult,
    private val saveProfiles: suspend (List<PrinterProfile>, String?) -> Boolean,
    private val newId: () -> String,
    private val nextOrder: () -> Int,
) {
    private val current = MutableStateFlow(AddPrinterState())
    val state = current.asStateFlow()
    private var probeJob: Job? = null
    private var revision = 0L
    private var verifiedRevision: Long? = null

    fun setDriver(value: DriverType) = editConnection { copy(driver = value) }
    fun setUrl(value: String) = editConnection { copy(baseUrl = value) }
    fun setSerial(value: String) = editConnection { copy(serial = value) }
    fun setApiKey(value: String) = editConnection { copy(apiKey = value) }

    private fun editConnection(edit: AddPrinterState.() -> AddPrinterState) {
        val before = current.value
        if (before.saving || before.saved) return
        val after = before.edit()
        if (before == after) return
        revision++
        verifiedRevision = null
        probeJob?.cancel()
        current.value = after.withoutProbe()
    }

    fun setName(name: String) {
        val draft = current.value
        if (!draft.saving && !draft.saved) current.value = draft.copy(name = name)
    }

    fun toggleSelected(id: String) {
        val draft = current.value
        if (draft.saving || draft.saved || verifiedRevision != revision || draft.discovered.none { it.externalId == id }) return
        current.value = draft.copy(selected = if (id in draft.selected) draft.selected - id else draft.selected + id)
    }

    fun test() {
        val draft = current.value
        if (draft.testing || draft.saving || draft.saved) return
        val request = ++revision
        verifiedRevision = null
        val spec = draft.driver.uiSpec()
        val error = when {
            normalizeBaseUrl(draft.baseUrl).isBlank() -> "Enter the printer address"
            spec.serialField && draft.serial.isBlank() -> "Enter the printer serial number"
            spec.credentialRequired && draft.apiKey.isBlank() -> "Enter the LAN access code"
            else -> null
        }
        current.value = draft.withoutProbe().copy(testing = error == null, error = error)
        if (error != null) return
        val profile = draft.profile()
        val key = draft.apiKey.takeIf { it.isNotBlank() }
        probeJob = scope.launch {
            val result = try {
                probeConnection(profile, key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ProbeResult(false, message = "Connection test failed")
            }
            if (revision != request) return@launch
            verifiedRevision = request.takeIf { result.ok }
            val discovered = if (spec.discoverySupported && result.ok) result.discoveredPrinters else emptyList()
            current.value = current.value.copy(
                testing = false,
                probe = result,
                discovered = discovered,
                selected = discovered.map { it.externalId }.toSet(),
                error = result.message.takeUnless { result.ok },
            )
        }
    }

    fun save() {
        val draft = current.value
        val probe = draft.probe ?: return
        if (!draft.canSave || verifiedRevision != revision) return
        val key = draft.apiKey.takeIf { it.isNotBlank() }
        val profiles = if (draft.driver.uiSpec().discoverySupported) {
            val firstOrder = nextOrder()
            draft.discovered.filter { it.externalId in draft.selected }.mapIndexed { index, printer ->
                PrinterProfile(
                    id = newId(), name = printer.name, driver = draft.driver,
                    baseUrl = normalizeBaseUrl(draft.baseUrl), driverOptions = printer.driverOptions,
                    sortOrder = firstOrder + index,
                )
            }
        } else {
            listOf(draft.profile(draft.name.ifBlank { probe.name ?: draft.driver.defaultPrinterName() }))
        }
        if (profiles.isEmpty()) return
        current.value = draft.copy(saving = true, error = null)
        scope.launch {
            val saved = try {
                saveProfiles(profiles, key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            current.value = if (saved) {
                verifiedRevision = null
                AddPrinterState(saved = true)
            } else {
                draft.copy(saving = false, error = "Could not save to secure storage. Try again.")
            }
        }
    }

    private fun AddPrinterState.withoutProbe() = copy(
        testing = false, probe = null, discovered = emptyList(), selected = emptySet(), error = null,
    )

    private fun AddPrinterState.profile(printerName: String = name.ifBlank { driver.defaultPrinterName() }) = PrinterProfile(
        id = newId(),
        name = printerName,
        driver = driver,
        baseUrl = normalizeBaseUrl(baseUrl),
        driverOptions = if (driver.uiSpec().serialField) buildJsonObject { put("serial", serial.trim()) }
        else JsonObject(emptyMap()),
        sortOrder = nextOrder(),
    )
}
