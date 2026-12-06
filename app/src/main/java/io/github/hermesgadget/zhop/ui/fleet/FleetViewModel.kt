package io.github.hermesgadget.zhop.ui.fleet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class FleetFilter(val label: String) {
    ALL("All"), PRINTING("Printing"), IDLE("Idle"), OFFLINE("Offline");

    fun matches(snapshot: PrinterSnapshot): Boolean = when (this) {
        ALL -> true
        PRINTING -> snapshot.isBusy
        IDLE -> snapshot.state == PrinterState.IDLE || snapshot.state == PrinterState.FINISHED
        OFFLINE -> snapshot.connection == ConnectionStatus.OFFLINE || snapshot.connection == ConnectionStatus.AUTH_ERROR || snapshot.state == PrinterState.OFFLINE
    }
}

data class FleetCardState(
    val profile: PrinterProfile,
    val snapshot: PrinterSnapshot,
)

data class FleetUiState(
    val cards: List<FleetCardState> = emptyList(),
    val filter: FleetFilter = FleetFilter.ALL,
    val groups: List<io.github.hermesgadget.zhop.core.model.PrinterGroup> = emptyList(),
    val selectedGroupId: String? = null,
    val total: Int = 0,
    val printing: Int = 0,
    val idle: Int = 0,
    val offline: Int = 0,
)

class FleetViewModel(
    private val repository: FleetRepository,
    settingsStore: io.github.hermesgadget.zhop.core.data.SettingsStore,
) : ViewModel() {
    private val filter = MutableStateFlow(FleetFilter.ALL)
    private val selectedGroup = MutableStateFlow<String?>(null)
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val groups = settingsStore.settings.map { it.groups }.distinctUntilChanged()

    val uiState: StateFlow<FleetUiState> = combine(
        repository.profiles,
        repository.snapshots,
        filter,
        selectedGroup,
        groups,
    ) { profiles, snapshots, activeFilter, activeGroupId, currentGroups ->
        val group = currentGroups.firstOrNull { it.id == activeGroupId }
        val visible = profiles
            .filter { it.visible }
            .filter { group == null || it.id in group.printerIds }
            .sortedBy { it.sortOrder }
        val allCards = visible.map { profile ->
            FleetCardState(profile, snapshots[profile.id] ?: PrinterSnapshot(printerId = profile.id))
        }
        FleetUiState(
            cards = allCards.filter { activeFilter.matches(it.snapshot) },
            filter = activeFilter,
            groups = currentGroups,
            selectedGroupId = group?.id,
            total = allCards.size,
            printing = allCards.count { FleetFilter.PRINTING.matches(it.snapshot) },
            idle = allCards.count { FleetFilter.IDLE.matches(it.snapshot) },
            offline = allCards.count { FleetFilter.OFFLINE.matches(it.snapshot) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FleetUiState())

    fun setFilter(value: FleetFilter) {
        filter.value = value
    }

    fun setGroup(id: String?) {
        selectedGroup.value = if (selectedGroup.value == id) null else id
    }

    /** Debug-only seed used by the screenshot gallery; never shown in release builds. */
    fun addDemoPrinter() {
        viewModelScope.launch {
            repository.saveProfile(
                PrinterProfile(
                    id = "demo-a1",
                    name = "Workshop A1 mini",
                    driver = DriverType.BAMBU_LAN,
                    baseUrl = "https://demo.invalid",
                    driverOptions = buildJsonObject { put("demo", true) },
                ),
                apiKey = null,
            )
        }
    }

    fun togglePause(profile: PrinterProfile, snapshot: PrinterSnapshot) {
        val command = if (snapshot.state == PrinterState.PRINTING) PrinterCommand.Pause else PrinterCommand.Resume
        viewModelScope.launch {
            when (val result = repository.execute(profile.id, command)) {
                is io.github.hermesgadget.zhop.core.model.CommandResult.Success ->
                    _events.emit(if (command == PrinterCommand.Pause) "Paused ${profile.name}" else "Resumed ${profile.name}")
                is io.github.hermesgadget.zhop.core.model.CommandResult.Failure ->
                    _events.emit(result.message)
            }
        }
    }
}
