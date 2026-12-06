package io.github.hermesgadget.zhop.core.data

import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hermesgadget.zhop.core.model.BackupPrinter
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.FailureKind
import io.github.hermesgadget.zhop.core.model.FleetBackup
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.ProbeResult
import io.github.hermesgadget.zhop.core.model.ZhopJson
import io.github.hermesgadget.zhop.driver.api.PrinterDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class FleetRepositoryTest {
    @Test fun batchMergeKeepsExistingObserverWithImmediateCollector() = runTest {
        batchKeepsObserver(yieldAfterCommit = true)
    }

    @Test fun batchMergeKeepsExistingObserverWithDeferredCollector() = runTest {
        batchKeepsObserver(yieldAfterCommit = false)
    }

    private suspend fun TestScope.batchKeepsObserver(yieldAfterCommit: Boolean) {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, null))
        runCurrent()
        val before = f.repo.snapshots.value.getValue(a.id)
        f.store.afterCommit = { if (yieldAfterCommit) runCurrent() }
        assertTrue(f.repo.saveProfiles(listOf(b), null))
        runCurrent()
        assertEquals(listOf(a.id, b.id), f.repo.profiles.value.map { it.id })
        assertEquals(listOf(a.id, b.id), f.driver.starts.map { it.first })
        assertSame(before, f.repo.snapshots.value[a.id])
    }

    @Test fun keyOnlyChangeRestartsButDisplayEditDoesNot() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "one"))
        runCurrent()
        assertTrue(f.repo.saveProfile(a.copy(name = "Renamed"), null))
        runCurrent()
        assertEquals(listOf(a.id to "one"), f.driver.starts)
        assertTrue(f.repo.saveProfile(a.copy(name = "Renamed"), "two"))
        runCurrent()
        assertEquals(listOf(a.id to "one", a.id to "two"), f.driver.starts)
    }

    @Test fun rejectedProfileSavePreservesKeyOnRestart() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        runCurrent()
        f.store.reject = true
        assertFalse(f.repo.saveProfile(a.copy(baseUrl = b.baseUrl), "replacement"))
        val reopened = f.open(this)
        runCurrent()
        assertEquals(a, reopened.profile(a.id))
        assertEquals(a.id to "old", f.driver.starts.last())
    }

    @Test fun rejectedDeleteKeepsCredential() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        runCurrent()
        f.store.reject = true
        assertFalse(f.repo.removeProfile(a.id))
        assertNotNull(f.repo.profile(a.id))
        assertTrue(f.repo.hasSecret(a.id))
    }

    @Test fun secondCredentialFailureDoesNotChangeExistingPair() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        runCurrent()
        f.legacy.failWriteAt = f.legacy.writes + 2
        f.staged.failWriteAt = f.staged.writes + 2
        assertFalse(f.repo.saveProfiles(listOf(a, b), "new"))
        val reopened = f.open(this)
        runCurrent()
        assertEquals(listOf(a), reopened.profiles.value)
        assertEquals(a.id to "old", f.driver.starts.last())
    }

    @Test fun backupDoesNotCommitPrefixWhenLaterProfileFails() = runTest {
        val f = Fixture(this)
        f.legacy.failWriteAt = 2
        f.staged.failWriteAt = 2
        val raw = ZhopJson.encodeToString(FleetBackup.serializer(), FleetBackup(
            exportedAt = "2026-01-01T00:00:00Z",
            printers = listOf(BackupPrinter(a, "one"), BackupPrinter(b, "two")),
        ))
        val result = f.repo.importBackup(raw)
        runCurrent()
        assertNotNull(result.error)
        assertEquals(0, result.imported)
        assertTrue(f.repo.profiles.value.isEmpty())
        assertFalse(f.repo.hasSecret(a.id))
    }

    @Test fun failedBatchProfileWriteDiscardsStagedKeys() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        f.store.reject = true
        assertFalse(f.repo.saveProfiles(listOf(a.copy(baseUrl = b.baseUrl), b), "new"))
        assertEquals(listOf("old"), f.staged.values.values.toList())
        assertEquals(listOf(a), f.repo.profiles.value)
        assertFalse(f.repo.updateProfiles(listOf(a.copy(sortOrder = 5))))
        assertEquals(0, f.repo.profile(a.id)?.sortOrder)
    }

    @Test fun restartSweepsInterruptedStagingWithoutAdoptingNewKey() = runTest {
        val f = Fixture(this)
        f.store.data.value = preferencesOf(
            stringPreferencesKey("profiles_json") to """[{"id":"a","name":"A","driver":"MOONRAKER","baseUrl":"http://a.invalid"}]""",
        )
        f.legacy.values[a.id] = "legacy"
        f.staged.values["uncommitted-revision"] = "uncommitted"
        runCurrent()
        assertEquals(listOf(a.id to "legacy"), f.driver.starts)
        assertTrue(f.staged.values.isEmpty())
        assertEquals("legacy", f.legacy.values[a.id])
        assertTrue(f.repo.saveProfile(a, "new"))
        val reopened = f.open(this)
        runCurrent()
        assertTrue(reopened.hasSecret(a.id))
        assertEquals(a.id to "new", f.driver.starts.last())
        assertFalse(f.legacy.values.containsKey(a.id))
    }

    @Test fun failedClearReportsFailureBeforeOrAfterCommitWithoutReactivatingOldKey() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        f.store.reject = true
        assertFalse(f.repo.clearSavedSecret(a.id))
        assertTrue(f.repo.hasSecret(a.id))
        f.store.reject = false
        f.staged.failRemove = true
        assertFalse(f.repo.clearSavedSecret(a.id))
        assertFalse(f.repo.hasSecret(a.id))
        assertEquals(listOf("old"), f.staged.values.values.toList())
        f.staged.failRemove = false
        val reopened = f.open(this)
        runCurrent()
        assertFalse(reopened.hasSecret(a.id))
        assertTrue(f.staged.values.isEmpty())
        assertEquals(a.id to null, f.driver.starts.last())
    }

    @Test fun commandsUsePreviousPairUntilReplacementCommits() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        f.store.beforeCommit = { entered.complete(Unit); resume.await() }
        val replacement = async { f.repo.saveProfile(a.copy(baseUrl = b.baseUrl), "new") }
        entered.await()
        f.repo.execute(a.id, PrinterCommand.Pause)
        assertEquals(listOf(a.baseUrl to "old"), f.driver.commands)
        resume.complete(Unit)
        assertTrue(replacement.await())
        f.repo.execute(a.id, PrinterCommand.Pause)
        assertEquals(listOf(a.baseUrl to "old", b.baseUrl to "new"), f.driver.commands)
    }

    @Test fun queuedEditAndStaleReorderDoNotResurrectDeletedPrinter() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        f.store.beforeCommit = { entered.complete(Unit); resume.await() }
        val removing = async { f.repo.removeProfile(a.id) }
        entered.await()
        val editing = async { f.repo.saveProfile(a.copy(name = "Edited"), "new") }
        runCurrent()
        resume.complete(Unit)
        assertTrue(removing.await())
        assertFalse(editing.await())
        assertFalse(f.repo.updateProfiles(listOf(a.copy(sortOrder = 4))))
        assertTrue(f.repo.profiles.value.isEmpty())
        assertTrue(f.staged.values.isEmpty())
    }

    @Test fun unreadableRevisionDoesNotBecomeAnUnauthenticatedCommand() = runTest {
        val f = Fixture(this)
        assertTrue(f.repo.saveProfile(a, "old"))
        f.staged.values.clear()
        val reopened = f.open(this)
        runCurrent()
        val result = reopened.execute(a.id, PrinterCommand.Pause) as CommandResult.Failure
        assertEquals(FailureKind.AUTH, result.kind)
        assertTrue(f.driver.commands.isEmpty())
        assertEquals(ConnectionStatus.AUTH_ERROR, reopened.snapshots.value[a.id]?.connection)
    }

    @Test fun retiredObserverCannotPublishFailureAfterRemoveAndReadd() = runTest {
        val f = Fixture(this)
        val failing = CompletableDeferred<Unit>()
        f.driver.beforeEnd = { key ->
            if (key == "old") {
                withContext(NonCancellable) { failing.await(); throw IOException("Retired observer") }
            } else {
                awaitCancellation()
            }
        }
        assertTrue(f.repo.saveProfile(a, "old"))
        runCurrent()
        assertTrue(f.repo.removeProfile(a.id))
        assertFalse(a.id in f.repo.snapshots.value)
        assertTrue(f.repo.saveProfile(a, "new"))
        runCurrent()
        assertEquals(ConnectionStatus.ONLINE, f.repo.snapshots.value[a.id]?.connection)
        failing.complete(Unit)
        runCurrent()
        assertEquals(ConnectionStatus.ONLINE, f.repo.snapshots.value[a.id]?.connection)
    }

    private class Fixture(scope: TestScope) {
        val store = FaultingStore()
        val legacy = FakePrefs()
        val staged = FakePrefs()
        val driver = FakeDriver()
        val repo = open(scope)
        fun open(scope: TestScope) = FleetRepository(
            ProfileStore(store), SecretStore(legacy.prefs, staged.prefs), listOf(driver), scope.backgroundScope,
            StandardTestDispatcher(scope.testScheduler),
        )
    }

    private class FaultingStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        var reject = false
        var beforeCommit: suspend () -> Unit = {}
        var afterCommit: suspend () -> Unit = {}
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            val next = transform(data.value)
            beforeCommit()
            if (reject) throw IOException("Fixture write failure")
            data.value = next
            afterCommit()
            return next
        }
    }

    private class FakePrefs {
        val values = mutableMapOf<String, String>()
        var writes = 0
        var failWriteAt = -1
        var failRemove = false
        val prefs = proxy<SharedPreferences> { name, args ->
            when (name) {
                "getString" -> values[args[0]] ?: args[1]
                "getAll" -> values.toMap()
                "edit" -> {
                    val changes = mutableMapOf<String, String?>()
                    proxy<SharedPreferences.Editor> { action, fields ->
                        when (action) {
                            "putString", "remove" -> {
                                changes[fields[0] as String] = fields.getOrNull(1) as String?
                                SELF
                            }
                            "commit" -> {
                                if (changes.values.any { it != null } && ++writes == failWriteAt ||
                                    changes.values.any { it == null } && failRemove
                                ) false else {
                                    for ((key, value) in changes) {
                                        if (value == null) values.remove(key) else values[key] = value
                                    }
                                    true
                                }
                            }
                            else -> error("Unexpected editor operation: $action")
                        }
                    }
                }
                else -> error("Unexpected preference operation: $name")
            }
        }
    }

    private class FakeDriver : PrinterDriver {
        val starts = mutableListOf<Pair<String, String?>>()
        val commands = mutableListOf<Pair<String, String?>>()
        var beforeEnd: suspend (String?) -> Unit = { awaitCancellation() }
        override val type = DriverType.MOONRAKER
        override fun capabilities(profile: PrinterProfile) = emptySet<Capability>()
        override suspend fun probe(profile: PrinterProfile, apiKey: String?) = ProbeResult(false)
        override fun observe(profile: PrinterProfile, apiKey: String?) = flow {
            starts += profile.id to apiKey
            emit(PrinterSnapshot(profile.id, connection = ConnectionStatus.ONLINE))
            beforeEnd(apiKey)
        }
        override suspend fun execute(profile: PrinterProfile, apiKey: String?, command: PrinterCommand): CommandResult {
            commands += profile.baseUrl to apiKey
            return CommandResult.Success()
        }
        override suspend fun listFiles(profile: PrinterProfile, apiKey: String?) = emptyList<PrintFile>()
    }

    private companion object {
        val a = PrinterProfile("a", "A", DriverType.MOONRAKER, "http://a.invalid")
        val b = PrinterProfile("b", "B", DriverType.MOONRAKER, "http://b.invalid", sortOrder = 1)
        val SELF = Any()
        inline fun <reified T> proxy(crossinline invoke: (String, Array<out Any?>) -> Any?): T {
            return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
                invoke(method.name, args ?: emptyArray()).let { if (it === SELF) self else it }
            } as T
        }
    }
}
