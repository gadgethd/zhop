package io.github.hermesgadget.zhop.core.schedule

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import java.io.File

internal fun testPreferences() = MemoryPreferences()

internal class MemoryPreferences : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
    override val data = kotlinx.coroutines.flow.MutableStateFlow(androidx.datastore.preferences.core.emptyPreferences())
    private val mutex = kotlinx.coroutines.sync.Mutex()
    override suspend fun updateData(transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences): androidx.datastore.preferences.core.Preferences {
        mutex.lock()
        try { return transform(data.value).also { data.value = it } }
        finally { mutex.unlock() }
    }
}
