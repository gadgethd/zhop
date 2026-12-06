package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.retainCamera
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

internal data class FleetEntry(val profile: PrinterProfile, val credential: CredentialRead)

/** Owns one observer per binding. Publications and retirement check the token under the same lock. */
internal class FleetSessions(drivers: List<PrinterDriver>, private val scope: CoroutineScope) {
    private val driversByType = drivers.associateBy { it.type }
    private val lock = Any()
    private val running = mutableMapOf<String, Running>()
    private val _snapshots = MutableStateFlow<Map<String, PrinterSnapshot>>(emptyMap())
    val snapshots = _snapshots.asStateFlow()

    private class Running(val entry: FleetEntry, val token: Any, val job: Job?)

    /** Only the repository's configuration owner calls this, with the complete committed fleet. */
    fun reconcile(fleet: Map<String, FleetEntry>) = synchronized(lock) {
        val retired = running.keys.filter { id -> fleet[id]?.profile?.driver?.let(driversByType::containsKey) != true }
        for (id in retired) running.remove(id)?.job?.cancel()
        if (retired.isNotEmpty()) _snapshots.value = _snapshots.value - retired

        for ((id, entry) in fleet) {
            val driver = driversByType[entry.profile.driver] ?: continue
            val current = running[id]
            if (current != null && current.job?.isActive != false && sameBinding(current.entry, entry)) continue

            val token = Any()
            running.remove(id)?.job?.cancel()
            val initial = PrinterSnapshot(id, connection = ConnectionStatus.CONNECTING)
            val problem = entry.credential.failureMessage
            if (problem != null) {
                running[id] = Running(entry, token, null)
                _snapshots.value += id to initial.copy(
                    connection = ConnectionStatus.AUTH_ERROR,
                    state = PrinterState.OFFLINE,
                    stateMessage = problem,
                )
                continue
            }
            _snapshots.value += id to initial
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val session = driver.bind(entry.profile, entry.credential.valueOrNull)
                    publish(id, token) { it.copy(capabilities = session.capabilities) }
                    session.observe().conflate().collect { snapshot ->
                        publish(id, token) { previous ->
                            // Camera metadata is optional and may vanish for one
                            // poll during a reconnect or a camera start. Keep the
                            // last link briefly instead of removing the camera UI.
                            val next = snapshot.retainCamera(previous)
                            if (samePresentation(previous, next)) previous else next
                        }
                    }
                    markOffline(id, token, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    markOffline(id, token, e.message ?: "Printer unreachable")
                }
            }
            running[id] = Running(entry, token, job)
            job.start()
        }
    }

    private fun markOffline(id: String, token: Any, message: String?) = publish(id, token) {
        it.copy(
            connection = ConnectionStatus.OFFLINE,
            state = PrinterState.OFFLINE,
            stateMessage = message ?: it.stateMessage,
            updatedAt = System.currentTimeMillis(),
        )
    }

    private inline fun publish(id: String, token: Any, transform: (PrinterSnapshot) -> PrinterSnapshot) {
        synchronized(lock) {
            if (running[id]?.token !== token) return
            val previous = _snapshots.value.getValue(id)
            val next = transform(previous)
            if (previous !== next) _snapshots.value += id to next
        }
    }

    private fun sameBinding(old: FleetEntry, new: FleetEntry): Boolean =
        old.profile.driver == new.profile.driver && old.profile.baseUrl == new.profile.baseUrl &&
            old.profile.driverOptions == new.profile.driverOptions &&
            old.credential::class == new.credential::class && old.credential.valueOrNull == new.credential.valueOrNull

    private fun samePresentation(previous: PrinterSnapshot, next: PrinterSnapshot): Boolean =
        previous.copy(updatedAt = 0, lastSeenAt = null) == next.copy(updatedAt = 0, lastSeenAt = null)
}
