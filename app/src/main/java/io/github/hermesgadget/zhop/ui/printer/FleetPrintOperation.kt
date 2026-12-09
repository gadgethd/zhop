package io.github.hermesgadget.zhop.ui.printer

import androidx.annotation.StringRes
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class FleetTarget(val id: String, val name: String)
internal enum class FleetTargetStatus { WAITING, SENDING, ACKNOWLEDGED, FAILED, UNKNOWN, NOT_SENT }
internal data class FleetTargetResult(
    val target: FleetTarget,
    val status: FleetTargetStatus,
    val detail: String? = null,
    @StringRes val detailRes: Int? = null,
)

internal sealed interface FleetPrintState {
    data object Idle : FleetPrintState

    data class Choosing(
        val id: Long,
        val sourceName: String,
        val fileName: String,
        val targets: List<FleetTarget>,
        val selected: Set<String> = emptySet(),
    ) : FleetPrintState

    data class Submitted(
        val id: Long,
        val sourceName: String,
        val fileName: String,
        val results: List<FleetTargetResult>,
        val running: Boolean = true,
    ) : FleetPrintState
}

/** Owned by the activity, not Files or its navigation entry. It never retries a Start. */
internal class FleetPrintOperation(
    private val scope: CoroutineScope,
    private val canAccessLan: () -> Boolean,
    private val send: suspend (source: String, target: String, file: PrintFile) -> CommandResult,
) {
    private val current = MutableStateFlow<FleetPrintState>(FleetPrintState.Idle)
    val state = current.asStateFlow()
    private var nextId = 0L
    private var draft: Draft? = null

    private data class Draft(val source: String, val file: PrintFile, val stillValid: () -> Boolean)

    fun prepare(source: String, sourceName: String, file: PrintFile, targets: List<PrinterProfile>, stillValid: () -> Boolean) {
        if (current.value != FleetPrintState.Idle || !canAccessLan() || !stillValid()) return
        draft = Draft(source, file, stillValid)
        current.value = FleetPrintState.Choosing(
            ++nextId, sourceName, file.name,
            targets.filter { it.id != source }.distinctBy { it.id }.map { FleetTarget(it.id, it.name) },
        )
    }

    fun toggle(id: Long, targetId: String) {
        val choice = current.value as? FleetPrintState.Choosing ?: return
        if (choice.id != id || choice.targets.none { it.id == targetId }) return
        val selection = choice.selected
        current.value = choice.copy(selected = if (targetId in selection) selection - targetId else selection + targetId)
    }

    fun start(id: Long) {
        val choice = current.value as? FleetPrintState.Choosing ?: return
        if (choice.id != id || choice.selected.isEmpty()) return
        val request = draft ?: return
        if (!request.stillValid() || !canAccessLan()) {
            dismiss(id)
            return
        }
        draft = null
        var operation = FleetPrintState.Submitted(
            choice.id, choice.sourceName, choice.fileName,
            choice.targets.filter { it.id in choice.selected }.map { FleetTargetResult(it, FleetTargetStatus.WAITING) },
        )
        // Publish before launching so two taps cannot both submit the same choice.
        current.value = operation
        scope.launch {
            fun record(index: Int, status: FleetTargetStatus, detail: String? = null, detailRes: Int? = null) {
                operation = operation.copy(results = operation.results.mapIndexed { i, result ->
                    if (i == index) result.copy(status = status, detail = detail, detailRes = detailRes) else result
                })
                current.value = operation
            }
            try {
                operation.results.forEachIndexed { index, result ->
                    ensureActive()
                    if (!canAccessLan()) {
                        record(index, FleetTargetStatus.NOT_SENT, detailRes = R.string.printer_fleet_local_access_off)
                        return@forEachIndexed
                    }
                    record(index, FleetTargetStatus.SENDING)
                    try {
                        when (val reply = send(request.source, result.target.id, request.file)) {
                            is CommandResult.Success -> record(index, FleetTargetStatus.ACKNOWLEDGED)
                            is CommandResult.Failure -> record(index, reply.kind.toFleetStatus(), reply.message)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        record(index, FleetTargetStatus.UNKNOWN, detailRes = R.string.printer_fleet_no_confirmation)
                    }
                }
            } finally {
                current.value = operation.copy(running = false, results = operation.results.map { result ->
                    when (result.status) {
                        FleetTargetStatus.SENDING -> result.copy(status = FleetTargetStatus.UNKNOWN)
                        FleetTargetStatus.WAITING -> result.copy(status = FleetTargetStatus.NOT_SENT)
                        else -> result
                    }
                })
            }
        }
    }

    fun invalidateChoice() {
        val choice = current.value as? FleetPrintState.Choosing ?: return
        dismiss(choice.id)
    }

    fun dismiss(id: Long) {
        when (val state = current.value) {
            is FleetPrintState.Choosing -> if (state.id != id) return
            is FleetPrintState.Submitted -> if (state.id != id || state.running) return
            FleetPrintState.Idle -> return
        }
        draft = null
        current.value = FleetPrintState.Idle
    }
}

private fun FailureKind.toFleetStatus() = when (this) {
    FailureKind.AUTH, FailureKind.PRINTER_REJECTED, FailureKind.UNSUPPORTED -> FleetTargetStatus.FAILED
    else -> FleetTargetStatus.UNKNOWN
}
