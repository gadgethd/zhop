package io.github.hermesgadget.zhop.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.ZhopJson
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.io.IOException

private val Context.profileDataStore by preferencesDataStore(name = "zhop_profiles")

// Missing reference = legacy key by profile ID. Empty reference = explicitly no key.
// References are opaque; neither these preferences nor recovery copies contain key material.
internal data class StoredFleet(
    val profiles: List<PrinterProfile>,
    val credentialRefs: Map<String, String> = emptyMap(),
)

internal class CorruptProfiles : IOException("Saved printer configuration is corrupt")

class ProfileStore internal constructor(
    private val store: DataStore<Preferences>,
    private val recoveryDirectory: File? = null,
) {
    constructor(context: Context) : this(context.profileDataStore, context.filesDir)

    private val profilesKey = stringPreferencesKey("profiles_json")
    private val refsKey = stringPreferencesKey("credential_refs_json")
    private val profileSerializer = ListSerializer(PrinterProfile.serializer())
    private val refsSerializer = MapSerializer(String.serializer(), String.serializer())

    internal suspend fun load(): StoredFleet = decode(store.data.first())

    internal suspend fun update(transform: (StoredFleet) -> StoredFleet): StoredFleet {
        val committed = store.edit { prefs ->
            val next = transform(decode(prefs))
            prefs[profilesKey] = ZhopJson.encodeToString(profileSerializer, next.profiles.sortedBy { it.sortOrder })
            prefs[refsKey] = ZhopJson.encodeToString(refsSerializer, next.credentialRefs)
        }
        return decode(committed)
    }

    private fun decode(prefs: Preferences): StoredFleet {
        val profiles = decodeJson(prefs, profilesKey) { ZhopJson.decodeFromString(profileSerializer, it) }
            ?: emptyList()
        val refs = decodeJson(prefs, refsKey) { ZhopJson.decodeFromString(refsSerializer, it) }
            ?: emptyMap()
        val ids = profiles.map { it.id }.toSet()
        val revisions = refs.values.filter { it.isNotEmpty() }
        if (ids.size != profiles.size || !ids.containsAll(refs.keys) || revisions.toSet().size != revisions.size) {
            throw CorruptProfiles()
        }
        return StoredFleet(profiles, refs)
    }

    private fun <T> decodeJson(prefs: Preferences, key: Preferences.Key<String>, decode: (String) -> T): T? {
        val raw = try {
            prefs[key] ?: return null
        } catch (_: ClassCastException) {
            throw CorruptProfiles()
        }
        return try {
            decode(raw)
        } catch (_: IllegalArgumentException) {
            recover(key.name, raw)
            throw CorruptProfiles()
        }
    }

    private fun recover(name: String, raw: String) {
        runCatching {
            val dir = File(recoveryDirectory ?: return, "recovery").apply { mkdirs() }
            File(dir, "$name-corrupt-${System.currentTimeMillis()}.json").writeText(raw)
        }
    }
}
