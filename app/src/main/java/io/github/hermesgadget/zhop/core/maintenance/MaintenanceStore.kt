package io.github.hermesgadget.zhop.core.maintenance

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hermesgadget.zhop.core.model.MaintenanceDueState.*
import io.github.hermesgadget.zhop.core.model.MaintenanceRecord
import io.github.hermesgadget.zhop.core.model.MaintenanceServiceEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal data class Usage(val prints: Long, val seconds: Long) {
    init { require(prints >= 0 && seconds >= 0) }
}

@Serializable
internal data class MaintenanceLedger(
    val record: MaintenanceRecord,
    val refreshedAt: Long? = null,
    val historyReduced: Boolean = false,
) {
    private val last get() = record.serviceHistory.lastOrNull()
    val printsSinceService get() = record.completedPrints - (last?.completedPrints ?: 0)
    val secondsSinceService get() = record.printSeconds - (last?.printSeconds ?: 0)
    fun withDueState(): MaintenanceLedger = copy(record = record.copy(dueState = when {
        refreshedAt == null || historyReduced -> UNKNOWN
        record.intervalPrints?.let { printsSinceService >= it } == true -> DUE
        record.intervalPrintSeconds?.let { secondsSinceService >= it } == true -> DUE
        record.intervalPrints == null && record.intervalPrintSeconds == null -> UNKNOWN
        else -> NOT_DUE
    }))
}

internal class MaintenanceStore(private val prefs: DataStore<Preferences>) {
    private val key = stringPreferencesKey("maintenance_v1")
    private fun decode(p: Preferences): Map<String, MaintenanceLedger> = p[key]?.let(Json::decodeFromString) ?: emptyMap()
    fun ledger(id: String, target: String) = prefs.data.map { decode(it)[keyFor(id, target)] }
    suspend fun get(id: String, target: String) = ledger(id, target).first()

    suspend fun setRule(id: String, target: String, prints: Long?, seconds: Long?) {
        require(prints == null || prints > 0)
        require(seconds == null || seconds > 0)
        update(id, target) { copy(record = record.copy(intervalPrints = prints, intervalPrintSeconds = seconds)) }
    }

    suspend fun refresh(id: String, target: String, usage: Usage, at: Long) = update(id, target) {
        if (at < (refreshedAt ?: Long.MIN_VALUE)) this else copy(
            record = record.copy(completedPrints = usage.prints, printSeconds = usage.seconds), refreshedAt = at,
            historyReduced = historyReduced || usage.prints < record.completedPrints || usage.seconds < record.printSeconds,
        )
    }

    suspend fun markDone(id: String, target: String, usage: Usage, at: Long) = update(id, target) {
        require(at >= (refreshedAt ?: Long.MIN_VALUE)) { "Refresh printer usage first." }
        copy(
            record = record.copy(completedPrints = usage.prints, printSeconds = usage.seconds,
                serviceHistory = record.serviceHistory.takeLast(99) + MaintenanceServiceEvent(at, usage.prints, usage.seconds)),
            refreshedAt = at, historyReduced = false,
        )
    }

    private fun keyFor(id: String, target: String) = "$id:$target"

    private suspend fun update(id: String, target: String, change: MaintenanceLedger.() -> MaintenanceLedger) {
        prefs.edit { prefs ->
            val all = decode(prefs)
            val itemKey = keyFor(id, target)
            val old = all[itemKey] ?: MaintenanceLedger(MaintenanceRecord(id, "service"))
            prefs[key] = Json.encodeToString(all + (itemKey to old.change().withDueState()))
        }
    }
}
