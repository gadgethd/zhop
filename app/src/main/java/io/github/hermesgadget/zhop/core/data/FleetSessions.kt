package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Owns the supervised observation job for each saved printer. A session is
 * restarted only when its connection identity or API key changes.
 */
internal class FleetSessions(
    drivers: List<PrinterDriver>,
    private val secretStore: SecretStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val driversByType = drivers.associateBy { it.type }
    private val jobs = ConcurrentHashMap<String, Job>()
    private val secrets = ConcurrentHashMap<String, String>()
    private val identities = ConcurrentHashMap<String, SessionIdentity>()
    private val generations = ConcurrentHashMap<String, Int>()

    private data class SessionIdentity(
        val driver: DriverType,
        val baseUrl: String,
        val driverOptions: JsonObject,
    )

    private val _snapshots = MutableStateFlow<Map<String, PrinterSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<String, PrinterSnapshot>> = _snapshots.asStateFlow()

    fun sync(profiles: List<PrinterProfile>) {
        val validIds = profiles.map { it.id }.toSet()
        jobs.keys.toList().filter { it !in validIds }.forEach { id ->
            jobs.remove(id)?.cancel()
            secrets.remove(id)
            identities.remove(id)
            generations.remove(id)
        }
        _snapshots.update { it.filterKeys { id -> id in validIds } }

        profiles.forEach { profile ->
            val driver = driversByType[profile.driver] ?: return@forEach
            val apiKey = secretStore.get(profile.id)
            val secretKey = apiKey ?: ""
            val session = driver.bind(profile, apiKey)
            val identity = SessionIdentity(profile.driver, profile.baseUrl, profile.driverOptions)
            val current = jobs[profile.id]
            val unchanged = current?.isActive == true &&
                identities[profile.id] == identity &&
                secrets[profile.id] == secretKey
            if (unchanged) return@forEach

            current?.cancel()
            secrets[profile.id] = secretKey
            identities[profile.id] = identity
            val generation = (generations[profile.id] ?: 0) + 1
            generations[profile.id] = generation
            val initial = PrinterSnapshot(
                printerId = profile.id,
                connection = ConnectionStatus.CONNECTING,
                capabilities = session.capabilities,
            )
            _snapshots.update { it + (profile.id to initial) }
            jobs[profile.id] = scope.launch {
                session.observe()
                    .catch { error ->
                        if (error is CancellationException) throw error
                        if (generations[profile.id] == generation) {
                            _snapshots.update { map ->
                                val previous = map[profile.id]
                                map + (profile.id to (previous ?: initial).copy(
                                    connection = ConnectionStatus.OFFLINE,
                                    state = PrinterState.OFFLINE,
                                    stateMessage = error.message ?: "Printer unreachable",
                                    updatedAt = System.currentTimeMillis(),
                                ))
                            }
                        }
                    }
                    .conflate()
                    .collect { snapshot ->
                        if (generations[profile.id] != generation) return@collect
                        if (generations[profile.id] != generation) return@collect
                        val previous = _snapshots.value[profile.id]
                        if (!samePresentation(previous, snapshot)) {
                            _snapshots.update { current ->
                                if (generations[profile.id] != generation) current
                                else current + (profile.id to snapshot)
                            }
                        }
                    }
                if (generations[profile.id] == generation) {
                    _snapshots.update { map ->
                        val previous = map[profile.id] ?: initial
                        map + (profile.id to previous.copy(
                            connection = ConnectionStatus.OFFLINE,
                            state = PrinterState.OFFLINE,
                            updatedAt = System.currentTimeMillis(),
                        ))
                    }
                }
            }
        }
    }

    private fun samePresentation(previous: PrinterSnapshot?, next: PrinterSnapshot): Boolean {
        if (previous == null) return false
        return previous.copy(updatedAt = 0, lastSeenAt = null) ==
            next.copy(updatedAt = 0, lastSeenAt = null)
    }
}
