package io.github.hermesgadget.zhop.ui

import io.github.hermesgadget.zhop.core.model.*
import io.github.hermesgadget.zhop.ui.printer.FleetPrintOperation
import io.github.hermesgadget.zhop.ui.printer.FleetPrintState
import io.github.hermesgadget.zhop.ui.printer.FleetTargetStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FleetPrintOperationTest {
    private val file = PrintFile("cube", "cube.gcode")
    private val targets = listOf("one", "two", "three").map { PrinterProfile(it, it, DriverType.MOONRAKER, "http://$it.local") }

    @Test fun `mixed outcomes remain visible and cannot be resubmitted`() = runTest {
        val started = mutableListOf<String>()
        val delayed = CompletableDeferred<CommandResult>()
        val operation = FleetPrintOperation(this, { true }) { _, target, _ ->
            started += target
            when (target) {
                "one" -> CommandResult.Success("ok")
                "two" -> CommandResult.Failure("busy", FailureKind.PRINTER_REJECTED)
                else -> delayed.await()
            }
        }
        operation.prepare("source", "Source", file, targets) { true }
        val choice = operation.state.value as FleetPrintState.Choosing
        assertTrue(choice.selected.isEmpty())
        operation.start(choice.id); runCurrent()
        assertTrue(started.isEmpty())
        targets.forEach { operation.toggle(choice.id, it.id) }
        operation.start(choice.id)
        operation.start(choice.id); runCurrent()
        val running = operation.state.value as FleetPrintState.Submitted
        assertEquals(listOf(FleetTargetStatus.ACKNOWLEDGED, FleetTargetStatus.FAILED, FleetTargetStatus.SENDING), running.results.map { it.status })
        operation.dismiss(choice.id)
        assertTrue(operation.state.value is FleetPrintState.Submitted)
        delayed.complete(CommandResult.Failure("timeout", FailureKind.TIMEOUT)); runCurrent()
        operation.start(choice.id); runCurrent()
        val finished = operation.state.value as FleetPrintState.Submitted
        assertFalse(finished.running)
        assertEquals(FleetTargetStatus.UNKNOWN, finished.results.last().status)
        assertEquals(listOf("one", "two", "three"), started)
    }

    @Test fun `a file from an expired folder cannot be dispatched from an open picker`() = runTest {
        var valid = true
        val operation = FleetPrintOperation(this, { true }) { _, _, _ -> error("must not send") }
        operation.prepare("source", "Source", file, targets) { valid }
        val choice = operation.state.value as FleetPrintState.Choosing
        operation.toggle(choice.id, targets.first().id)
        valid = false
        operation.start(choice.id); runCurrent()
        assertEquals(FleetPrintState.Idle, operation.state.value)
    }

    @Test fun `revoked permission leaves remaining targets unsent`() = runTest {
        var allowed = true
        val started = mutableListOf<String>()
        val operation = FleetPrintOperation(this, { allowed }) { _, target, _ ->
            started += target
            allowed = false
            CommandResult.Success("ok")
        }
        operation.prepare("source", "Source", file, targets) { true }
        val choice = operation.state.value as FleetPrintState.Choosing
        targets.forEach { operation.toggle(choice.id, it.id) }
        operation.start(choice.id); runCurrent()
        val finished = operation.state.value as FleetPrintState.Submitted
        assertEquals(listOf(FleetTargetStatus.ACKNOWLEDGED, FleetTargetStatus.NOT_SENT, FleetTargetStatus.NOT_SENT), finished.results.map { it.status })
        assertEquals(listOf("one"), started)
    }
}
