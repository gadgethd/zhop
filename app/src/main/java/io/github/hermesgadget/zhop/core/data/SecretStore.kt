package io.github.hermesgadget.zhop.core.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecretStore(context: Context) {
    private val prefs: SharedPreferences? = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "zhop_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrNull()

    /** True only when the encrypted store opened successfully. */
    val available: Boolean get() = prefs != null

    fun get(profileId: String): String? = prefs?.getString(profileId, null)?.takeIf { it.isNotBlank() }

    /** Returns false instead of silently dropping a credential. */
    @Suppress("UseKtx")
    fun put(profileId: String, apiKey: String): Boolean {
        val store = prefs ?: return false
        return runCatching { store.edit().putString(profileId, apiKey).commit() }.getOrDefault(false)
    }

    @Suppress("UseKtx")
    fun remove(profileId: String): Boolean {
        val store = prefs ?: return false
        return runCatching { store.edit().remove(profileId).commit() }.getOrDefault(false)
    }
}
