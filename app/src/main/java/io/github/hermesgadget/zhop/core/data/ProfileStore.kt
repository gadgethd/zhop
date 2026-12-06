package io.github.hermesgadget.zhop.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.ZhopJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

private val Context.profileDataStore by preferencesDataStore(name = "zhop_profiles")

enum class StoreHealth { OK, CORRUPT }

class ProfileStore(private val context: Context) {
    private val key = stringPreferencesKey("profiles_json")
    private val serializer = ListSerializer(PrinterProfile.serializer())
    private val _health = MutableStateFlow(StoreHealth.OK)
    val health: StateFlow<StoreHealth> = _health.asStateFlow()

    val profiles: Flow<List<PrinterProfile>> = context.profileDataStore.data
        .catch {
            _health.value = StoreHealth.CORRUPT
            emit(androidx.datastore.preferences.core.emptyPreferences())
        }
        .map { prefs ->
            val raw = prefs[key] ?: return@map emptyList()
            runCatching { ZhopJson.decodeFromString(serializer, raw) }
                .onFailure {
                    _health.value = StoreHealth.CORRUPT
                    recover(raw)
                }
                .getOrDefault(emptyList())
        }

    suspend fun save(profile: PrinterProfile): Boolean = update { current ->
        val index = current.indexOfFirst { it.id == profile.id }
        if (index >= 0) current.toMutableList().apply { set(index, profile) }
        else current + profile
    }

    suspend fun saveAll(profiles: List<PrinterProfile>): Boolean = update { current ->
        val byId = current.associateBy { it.id }.toMutableMap()
        profiles.forEach { byId[it.id] = it }
        byId.values.sortedBy { it.sortOrder }
    }

    suspend fun remove(id: String): Boolean = update { current -> current.filterNot { it.id == id } }

    private suspend fun update(transform: (List<PrinterProfile>) -> List<PrinterProfile>): Boolean {
        var written = true
        context.profileDataStore.edit { prefs ->
            val raw = prefs[key]
            val current = if (raw == null) {
                emptyList()
            } else {
                runCatching { ZhopJson.decodeFromString(serializer, raw) }.getOrElse {
                    _health.value = StoreHealth.CORRUPT
                    recover(raw)
                    written = false
                    return@edit
                }
            }
            if (!written) return@edit
            val next = transform(current).sortedBy { it.sortOrder }
            prefs[key] = ZhopJson.encodeToString(serializer, next)
        }
        return written
    }

    private fun recover(raw: String) {
        runCatching {
            val dir = File(context.filesDir, "recovery").apply { mkdirs() }
            File(dir, "profiles-corrupt-${System.currentTimeMillis()}.json").writeText(raw)
        }
    }
}
