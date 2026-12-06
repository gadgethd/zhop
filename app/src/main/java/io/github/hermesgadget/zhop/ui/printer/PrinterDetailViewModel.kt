package io.github.hermesgadget.zhop.ui.printer

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.core.data.FileGateway
import io.github.hermesgadget.zhop.core.gcode.GcodePreview
import io.github.hermesgadget.zhop.core.gcode.extractGcodeFrom3mf
import io.github.hermesgadget.zhop.core.gcode.parseGcode
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FilePreview
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MaintenanceItem
import io.github.hermesgadget.zhop.core.model.OutputPin
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.StartOptions
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.core.model.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PrinterDetailViewModel(
    private val repository: FleetRepository,
    private val fileGateway: FileGateway,
    private val printerId: String,
) : ViewModel() {

    val profile: StateFlow<PrinterProfile?> = repository.profiles
        .map { list -> list.firstOrNull { it.id == printerId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repository.profile(printerId))

    val snapshot: StateFlow<PrinterSnapshot> = repository.snapshots
        .map { it[printerId] ?: PrinterSnapshot(printerId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrinterSnapshot(printerId))

    private val browser = FolderBrowser(printerId, viewModelScope) { id, folder ->
        FolderContents(repository.listFiles(id, folder), repository.folders(id, folder))
    }
    internal val folder = browser.state
    private val _printedFiles = MutableStateFlow<Set<String>>(emptySet())
    val printedFiles: StateFlow<Set<String>> = _printedFiles
    private val _console = MutableStateFlow<List<String>>(emptyList())
    val console: StateFlow<List<String>> = _console
    private val _previews = MutableStateFlow<List<FilePreview>>(emptyList())
    val previews: StateFlow<List<FilePreview>> = _previews
    private val _loadingPreviews = MutableStateFlow(false)
    val loadingPreviews: StateFlow<Boolean> = _loadingPreviews
    private var previewJob: Job? = null
    private val _gcodeViewer = MutableStateFlow<GcodeViewerState>(GcodeViewerState.Idle)
    val gcodeViewer: StateFlow<GcodeViewerState> = _gcodeViewer
    private var gcodeJob: Job? = null
    private var printedFilesLoaded = false
    private var loadingPrintedFiles = false
    private var pendingDownload: PrintFile? = null
    private var pendingUpload: UploadRequest? = null
    private var uploading = false

    private data class UploadRequest(val location: FolderLocation, val destination: UploadDestination.Library)

    private val _macros = MutableStateFlow<List<Macro>>(emptyList())
    val macros: StateFlow<List<Macro>> = _macros
    private val _loadingMacros = MutableStateFlow(false)
    val loadingMacros: StateFlow<Boolean> = _loadingMacros
    private val _pins = MutableStateFlow<List<OutputPin>>(emptyList())
    val pins: StateFlow<List<OutputPin>> = _pins
    private val _loadingPins = MutableStateFlow(false)
    val loadingPins: StateFlow<Boolean> = _loadingPins
    private val _powerDevices = MutableStateFlow<List<PowerDevice>>(emptyList())
    val powerDevices: StateFlow<List<PowerDevice>> = _powerDevices
    private val _loadingPower = MutableStateFlow(false)
    val loadingPower: StateFlow<Boolean> = _loadingPower
    private val _maintenance = MutableStateFlow<List<MaintenanceItem>>(emptyList())
    val maintenance: StateFlow<List<MaintenanceItem>> = _maintenance
    private val _updates = MutableStateFlow<List<UpdateInfo>>(emptyList())
    val updates: StateFlow<List<UpdateInfo>> = _updates
    private val _spoolman = MutableStateFlow(SpoolmanStatus())
    val spoolman: StateFlow<SpoolmanStatus> = _spoolman
    private val _loadingSpoolman = MutableStateFlow(false)
    val loadingSpoolman: StateFlow<Boolean> = _loadingSpoolman
    private val _configText = MutableStateFlow<String?>(null)
    val configText: StateFlow<String?> = _configText
    private val _loadingConfig = MutableStateFlow(false)
    val loadingConfig: StateFlow<Boolean> = _loadingConfig
    private val _bedMesh = MutableStateFlow<BedMesh?>(null)
    val bedMesh: StateFlow<BedMesh?> = _bedMesh
    private val _loadingBedMesh = MutableStateFlow(false)
    val loadingBedMesh: StateFlow<Boolean> = _loadingBedMesh
    private val _loadingSystem = MutableStateFlow(false)
    val loadingSystem: StateFlow<Boolean> = _loadingSystem
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history
    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue
    private val _loadingJobs = MutableStateFlow(false)
    val loadingJobs: StateFlow<Boolean> = _loadingJobs
    private val _timelapses = MutableStateFlow<List<Timelapse>>(emptyList())
    val timelapses: StateFlow<List<Timelapse>> = _timelapses
    private val _loadingTimelapses = MutableStateFlow(false)
    val loadingTimelapses: StateFlow<Boolean> = _loadingTimelapses

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private fun appendConsole(line: String) {
        _console.value = (_console.value + line).takeLast(80)
    }

    private fun loadInto(
        loading: MutableStateFlow<Boolean>? = null,
        block: suspend () -> Unit,
    ) {
        if (loading?.value == true) return
        viewModelScope.launch {
            loading?.value = true
            try {
                block()
            } finally {
                loading?.value = false
            }
        }
    }

    private fun runAction(
        echo: String?,
        refresh: (() -> Unit)? = null,
        block: suspend () -> CommandResult,
    ) {
        echo?.let { appendConsole("> $it") }
        viewModelScope.launch {
            when (val result = block()) {
                is CommandResult.Success -> {
                    if (echo != null) appendConsole("ok")
                    refresh?.invoke()
                    _events.emit(result.message)
                }
                is CommandResult.Failure -> {
                    if (echo != null) appendConsole("error: ${result.message}")
                    _events.emit(result.message)
                }
            }
        }
    }

    fun refreshFiles() {
        browser.refresh()
        if (!printedFilesLoaded && !loadingPrintedFiles) {
            loadingPrintedFiles = true
            viewModelScope.launch {
                try {
                    val history = repository.history(printerId, 100)
                    if (!printedFilesLoaded) {
                        _printedFiles.value = history.map { it.fileName }.toSet()
                        printedFilesLoaded = true
                    }
                } finally {
                    loadingPrintedFiles = false
                }
            }
        }
    }

    fun openFolder(requestId: Long, folder: PrinterFolder) = browser.open(requestId, folder)

    fun goUp() = browser.up()

    fun createFolder(requestId: Long, name: String) {
        val location = browser.authorize(requestId) ?: return
        runAction(null, refresh = { browser.refreshIfAffected(location) }) {
            repository.createFolder(location.printerId, location.folder, name)
        }
    }

    fun loadPreviews(file: PrintFile) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            _loadingPreviews.value = true
            try {
                _previews.value = repository.filePreviews(printerId, file)
            } finally {
                _loadingPreviews.value = false
            }
        }
    }

    fun openGcode(requestId: Long, file: PrintFile) {
        if (browser.authorize(requestId, listOf(file)) == null) return
        gcodeJob?.cancel()
        gcodeJob = viewModelScope.launch {
            _gcodeViewer.value = GcodeViewerState.Loading(file)
            val maxBytes = (if (file.name.endsWith(".3mf", true)) 120 else 40) * 1024L * 1024L
            if (file.sizeBytes != null && file.sizeBytes > maxBytes) {
                _gcodeViewer.value = GcodeViewerState.Failed(file, "This file is too large to preview on the phone.")
                return@launch
            }
            val bytes = downloadFile(file)
            if (bytes == null) {
                _gcodeViewer.value = GcodeViewerState.Failed(file, "Could not download this G-code file.")
                return@launch
            }
            if (bytes.size > maxBytes) {
                _gcodeViewer.value = GcodeViewerState.Failed(file, "This file is too large to preview on the phone.")
                return@launch
            }
            val text = withContext(Dispatchers.Default) {
                if (file.name.endsWith(".3mf", true)) extractGcodeFrom3mf(bytes) else bytes.decodeToString()
            }
            if (text == null) {
                _gcodeViewer.value = GcodeViewerState.Failed(file, "No G-code plate was found in this 3MF archive.")
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) { parseGcode(text) }
            _gcodeViewer.value = if (parsed.isEmpty) {
                GcodeViewerState.Failed(file, "No extruding moves were found in this file.")
            } else {
                GcodeViewerState.Ready(file, parsed)
            }
        }
    }

    fun closeGcode() {
        gcodeJob?.cancel()
        _gcodeViewer.value = GcodeViewerState.Idle
    }

    fun loadMacros() = loadInto(_loadingMacros) {
        _macros.value = repository.macros(printerId)
    }

    fun loadPins() = loadInto(_loadingPins) {
        _pins.value = repository.pins(printerId)
    }

    fun loadPowerDevices() = loadInto(_loadingPower) {
        _powerDevices.value = repository.powerDevices(printerId)
    }

    fun loadSystem() = loadInto(_loadingSystem) {
        _maintenance.value = repository.maintenance(printerId)
        _updates.value = repository.updates(printerId)
    }

    fun performMaintenance(item: MaintenanceItem) = runAction(null, refresh = ::loadSystem) {
        repository.performMaintenance(printerId, item.id)
    }

    fun loadSpoolman() = loadInto(_loadingSpoolman) {
        _spoolman.value = repository.spoolman(printerId)
    }

    fun loadConfig() = loadInto(_loadingConfig) {
        _configText.value = repository.configuration(printerId)
    }

    fun loadBedMesh() = loadInto(_loadingBedMesh) {
        _bedMesh.value = repository.bedMesh(printerId)
    }

    fun setPower(device: PowerDevice, on: Boolean) = runAction(null, refresh = ::loadPowerDevices) {
        repository.setPower(printerId, device.id, on)
    }

    fun loadJobs() = loadInto(_loadingJobs) {
        _history.value = repository.history(printerId, 50)
        _queue.value = repository.queue(printerId)
        _printedFiles.value = _history.value.map { it.fileName }.toSet()
        printedFilesLoaded = true
    }

    fun loadTimelapses() = loadInto(_loadingTimelapses) {
        _timelapses.value = repository.timelapses(printerId)
    }

    suspend fun timelapseBytes(item: Timelapse): ByteArray? = repository.timelapseBytes(printerId, item)

    fun cancelQueueItem(item: QueueItem) = runAction(null, refresh = ::loadJobs) {
        repository.cancelQueueItem(printerId, item)
    }

    fun reprintHistory(entry: HistoryEntry) = runAction(null) {
        repository.reprintHistory(printerId, entry)
    }

    fun startQueue() = runAction(null, refresh = ::loadJobs) {
        repository.queueStart(printerId)
    }

    fun pauseQueue() = runAction(null, refresh = ::loadJobs) {
        repository.queuePause(printerId)
    }

    fun moveQueueItem(item: QueueItem, delta: Int) {
        val items = _queue.value.sortedBy { it.position }
        val index = items.indexOfFirst { it.id == item.id }
        val target = index + delta
        if (index < 0 || target !in items.indices) return
        runAction(null, refresh = ::loadJobs) {
            repository.moveQueueItem(printerId, item, target, items)
        }
    }

    fun runMacro(macro: Macro, parameters: Map<String, String> = emptyMap()) {
        execute(PrinterCommand.RunMacro(macro.name, parameters))
    }

    fun excludeObject(name: String) {
        execute(PrinterCommand.RunGcode("EXCLUDE_OBJECT NAME=$name"))
    }

    fun setPin(pin: OutputPin, value: Float) {
        execute(PrinterCommand.SetPin(pin.id, value))
    }

    fun deleteFile(requestId: Long, file: PrintFile) {
        val location = browser.authorize(requestId, listOf(file)) ?: return
        runAction(null, refresh = { browser.refreshIfAffected(location) }) {
            repository.deleteFile(location.printerId, file)
        }
    }

    fun renameFile(requestId: Long, file: PrintFile, newName: String) {
        val location = browser.authorize(requestId, listOf(file)) ?: return
        runAction(null, refresh = { browser.refreshIfAffected(location) }) {
            repository.renameFile(location.printerId, file, newName)
        }
    }

    fun moveFile(requestId: Long, file: PrintFile, destination: PrinterFolder?) {
        val location = browser.authorize(requestId, listOf(file)) ?: return
        if (destination != null && destination !in folder.value.folders) return
        runAction(null, refresh = { browser.refreshIfAffected(location, location.copy(folder = destination)) }) {
            repository.moveFile(location.printerId, file, destination)
        }
    }

    fun deleteFiles(requestId: Long, files: List<PrintFile>) {
        val location = browser.authorize(requestId, files) ?: return
        batchFiles(files, "Deleted", { browser.refreshIfAffected(location) }) { file ->
            repository.deleteFile(location.printerId, file)
        }
    }

    fun moveFiles(requestId: Long, files: List<PrintFile>, destination: PrinterFolder?) {
        val location = browser.authorize(requestId, files) ?: return
        if (destination != null && destination !in folder.value.folders) return
        batchFiles(files, "Moved", { browser.refreshIfAffected(location, location.copy(folder = destination)) }) { file ->
            repository.moveFile(location.printerId, file, destination)
        }
    }

    private fun batchFiles(
        files: List<PrintFile>,
        verb: String,
        refresh: () -> Unit,
        action: suspend (PrintFile) -> CommandResult,
    ) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            var completed = 0
            var lastError: String? = null
            files.forEach { file ->
                when (val result = action(file)) {
                    is CommandResult.Success -> completed++
                    is CommandResult.Failure -> lastError = result.message
                }
            }
            refresh()
            _events.emit(
                if (lastError == null) {
                    "$verb $completed file${if (completed == 1) "" else "s"}"
                } else {
                    "$verb $completed of ${files.size}; $lastError"
                },
            )
        }
    }

    fun beginUpload(requestId: Long): Boolean {
        val location = browser.authorize(requestId) ?: return false
        if (pendingUpload != null || uploading) return false
        val driver = repository.profile(location.printerId)?.driver ?: return false
        val destination = UploadDestination.forFolder(driver, location.folder) as? UploadDestination.Library ?: return false
        pendingUpload = UploadRequest(location, destination)
        return true
    }

    fun upload(uri: Uri?) {
        val request = pendingUpload ?: return
        pendingUpload = null
        if (uri == null) return
        uploading = true
        viewModelScope.launch {
            try {
                val document = withContext(Dispatchers.IO) {
                    try {
                        fileGateway.read(uri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                if (document == null) {
                    _events.emit("Could not read that file, or it is larger than 200 MB.")
                    return@launch
                }
                val name = request.destination.uploadName(document.name)
                if (name == null) {
                    _events.emit("That document does not have a valid file name.")
                    return@launch
                }
                val result = repository.uploadFile(request.location.printerId, name, document.bytes, request.destination.folder)
                when (result) {
                    is CommandResult.Success -> {
                        browser.refreshIfAffected(request.location)
                        _events.emit(result.message)
                    }
                    is CommandResult.Failure -> _events.emit(result.message)
                }
            } finally {
                uploading = false
            }
        }
    }

    fun beginDownload(requestId: Long, file: PrintFile): Boolean {
        if (browser.authorize(requestId, listOf(file)) == null || pendingDownload != null) return false
        pendingDownload = file
        return true
    }

    fun downloadTo(uri: Uri?) {
        val file = pendingDownload ?: return
        pendingDownload = null
        if (uri == null) return
        viewModelScope.launch {
            val bytes = repository.downloadFile(printerId, file)
            if (bytes == null) {
                _events.emit("Could not download ${file.name}.")
                return@launch
            }
            val written = withContext(Dispatchers.IO) { fileGateway.write(uri, bytes) }
            if (!written) _events.emit("Could not save ${file.name}.")
        }
    }

    suspend fun downloadFile(file: PrintFile): ByteArray? = repository.downloadFile(printerId, file)

    fun execute(command: PrinterCommand) = runAction(command.consoleLabel()) {
        repository.execute(printerId, command)
    }

    fun startFile(requestId: Long, file: PrintFile, options: StartOptions) {
        if (browser.authorize(requestId, listOf(file)) != null) execute(PrinterCommand.StartFile(file, options))
    }

    internal fun prepareFleetPrint(requestId: Long, file: PrintFile, operation: FleetPrintOperation) {
        val location = browser.authorize(requestId, listOf(file)) ?: return
        val source = repository.profile(location.printerId) ?: return
        operation.prepare(source.id, source.name, file, repository.fleetTargets(source.id)) {
            browser.authorize(requestId, listOf(file)) == location
        }
    }

    fun sendConsole(script: String) {
        if (script.isBlank()) return
        runAction(script) { repository.execute(printerId, PrinterCommand.RunGcode(script)) }
    }
}


sealed interface GcodeViewerState {
    data object Idle : GcodeViewerState
    data class Loading(val file: PrintFile) : GcodeViewerState
    data class Ready(val file: PrintFile, val preview: GcodePreview) : GcodeViewerState
    data class Failed(val file: PrintFile, val message: String) : GcodeViewerState
}
