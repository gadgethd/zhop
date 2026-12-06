package io.github.hermesgadget.zhop.core.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException

internal sealed interface CredentialRead {
    class Present(val value: String) : CredentialRead
    data object Missing : CredentialRead
    data object Unavailable : CredentialRead
    data object Corrupt : CredentialRead
}

internal val CredentialRead.valueOrNull: String? get() = (this as? CredentialRead.Present)?.value
internal val CredentialRead.failureMessage: String? get() = when (this) {
    CredentialRead.Unavailable -> "Secure storage is unavailable"
    CredentialRead.Corrupt -> "The saved key could not be read"
    else -> null
}

class SecretStore internal constructor(
    private val legacy: SharedPreferences?,
    private val revisions: SharedPreferences?,
) {
    constructor(context: Context) : this(open(context, "zhop_secrets"), open(context, "zhop_secret_revisions"))

    internal fun read(id: String, reference: String?): CredentialRead {
        if (reference == "") return CredentialRead.Missing
        val store = (if (reference == null) legacy else revisions) ?: return CredentialRead.Unavailable
        return try {
            val value = store.getString(reference ?: id, null)?.takeIf { it.isNotBlank() }
            when {
                value != null -> CredentialRead.Present(value)
                reference == null -> CredentialRead.Missing
                else -> CredentialRead.Corrupt
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CredentialRead.Corrupt
        }
    }

    internal fun stage(reference: String, value: String): Boolean = edit(revisions) { putString(reference, value) }

    internal fun retire(id: String, reference: String?): Boolean = when (reference) {
        "" -> true
        null -> edit(legacy) { remove(id) }
        else -> edit(revisions) { remove(reference) }
    }

    /** Run only with a successfully loaded complete fleet and no staging in progress. */
    internal fun prune(fleet: StoredFleet): Boolean {
        val legacyIds = fleet.profiles.map { it.id }.toSet() - fleet.credentialRefs.keys
        val legacyClean = prune(legacy, legacyIds)
        val revisionsClean = prune(revisions, fleet.credentialRefs.values.filter { it.isNotEmpty() }.toSet())
        return legacyClean && revisionsClean
    }

    private fun prune(store: SharedPreferences?, keep: Set<String>): Boolean = attempt {
        val obsolete = (store ?: return@attempt false).all.keys - keep
        obsolete.isEmpty() || edit(store) { obsolete.forEach { remove(it) } }
    }

    @Suppress("UseKtx")
    private fun edit(store: SharedPreferences?, apply: SharedPreferences.Editor.() -> Unit): Boolean = attempt {
        store?.edit()?.apply(apply)?.commit() == true
    }

    private inline fun attempt(block: () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private companion object {
        fun open(context: Context, name: String): SharedPreferences? = runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                name,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrNull()
    }
}
