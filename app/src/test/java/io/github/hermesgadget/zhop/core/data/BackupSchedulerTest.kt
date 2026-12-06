package io.github.hermesgadget.zhop.core.data

import io.github.hermesgadget.zhop.core.model.AutomaticBackupSettings
import io.github.hermesgadget.zhop.core.schedule.testPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.Instant

class BackupSchedulerTest {
    @Test fun backupIsDisabledByDefaultAndDoesNotReadOrWrite() = runTest {
        val f = Fixture()
        f.scheduler.run()
        assertTrue(f.folder.files.isEmpty())
        assertTrue(f.exportRequests.isEmpty())
    }

    @Test fun enablingSchedulesTheSelectedFolderAndExcludesKeysByDefault() = runTest {
        val f = Fixture()
        f.enable()
        assertEquals(listOf(1), f.scheduled)
        assertEquals(f.time + DAY, f.status().nextRunAtEpochMillis)
        f.time += DAY
        f.scheduler.run()
        assertEquals(listOf(false), f.exportRequests)
        assertEquals("export", f.folder.files.values.single())
        assertTrue(f.folder.files.keys.single().startsWith("zhop-auto-20260102T000000"))
        assertEquals(f.time, f.status().lastSuccessAtEpochMillis)
        assertEquals(f.time + DAY, f.status().nextRunAtEpochMillis)
    }

    @Test fun explicitKeyInclusionAndIntervalChangesUseTheSavedPreferences() = runTest {
        val f = Fixture()
        f.enable()
        f.scheduler.setInterval(7)
        f.scheduler.setIncludeSecrets(true)
        assertEquals(listOf(1, 7), f.scheduled)
        f.scheduler.run()
        assertEquals(listOf(true), f.exportRequests)
        assertEquals(f.time + 7 * DAY, f.status().nextRunAtEpochMillis)
        f.scheduler.setEnabled(false)
        assertEquals(listOf(1, 7, null), f.scheduled)
        assertNull(f.status().nextRunAtEpochMillis)
    }

    @Test fun retentionOnlyRemovesTrackedDocumentsAndKeepsNewest() = runTest {
        val f = Fixture()
        val unrelated = "zhop-auto-20250101T000000.000Z-unrelated.json"
        f.folder.files[unrelated] = "not created by Zhop"
        f.enable()
        f.scheduler.setRetention(2)
        repeat(3) { f.scheduler.run(); f.time += DAY }
        assertEquals(f.folder.files.keys.toList().drop(1), f.folder.owned)
        assertEquals(2, f.folder.owned.size)
        assertTrue(f.folder.owned[0].startsWith("zhop-auto-20260102"))
        assertTrue(f.folder.owned[1].startsWith("zhop-auto-20260103"))
        assertEquals("not created by Zhop", f.folder.files[unrelated])
    }

    @Test fun writeFailureKeepsPriorBackupAndReportsOnlySafeDetails() = runTest {
        val f = Fixture()
        f.enable()
        f.scheduler.setRetention(1)
        f.scheduler.run()
        val previous = f.folder.files.toMap()
        f.folder.failWrite = true
        f.time += DAY
        f.scheduler.run()
        assertEquals(previous, f.folder.files)
        assertEquals(f.time - DAY, f.status().lastSuccessAtEpochMillis)
        assertEquals(f.time, f.status().lastFailureAtEpochMillis)
        assertEquals("Could not write the backup. Check the folder and available space.", f.status().lastFailureReason)
        assertEquals(f.time + DAY, f.status().nextRunAtEpochMillis)
    }

    @Test fun retentionFailureDoesNotHideTheSuccessfulWrite() = runTest {
        val f = Fixture()
        f.enable()
        f.scheduler.setRetention(1)
        f.scheduler.run()
        f.folder.failDelete = true
        f.time += DAY
        f.scheduler.run()
        assertEquals(2, f.folder.owned.size)
        assertEquals(f.time, f.status().lastSuccessAtEpochMillis)
        assertEquals(f.time, f.status().lastFailureAtEpochMillis)
        assertNotNull(f.status().lastFailureReason)
    }

    @Test fun revokedFolderPermissionDisablesTheScheduleWithoutWriting() = runTest {
        val f = Fixture()
        f.enable()
        f.folder.available = false
        f.scheduler.run()
        assertFalse(f.status().enabled)
        assertNull(f.status().nextRunAtEpochMillis)
        assertEquals(f.time, f.status().lastFailureAtEpochMillis)
        assertEquals("Backup folder access was lost. Choose the folder again.", f.status().lastFailureReason)
        assertEquals(listOf(1, null), f.scheduled)
        assertTrue(f.folder.files.isEmpty())
    }

    private class Fixture {
        var time = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        val store = SettingsStore(testPreferences())
        val folder = MemoryFolder()
        val scheduled = mutableListOf<Int?>()
        val exportRequests = mutableListOf<Boolean>()
        val scheduler = BackupScheduler(store, folder, { scheduled += it }, { _, includeSecrets ->
            exportRequests += includeSecrets
            "export"
        }, now = { time })
        suspend fun enable() {
            scheduler.selectFolder("local-tree")
            scheduler.setEnabled(true)
        }
        suspend fun status(): AutomaticBackupSettings = store.settings.first().automaticBackup
    }

    private class MemoryFolder : BackupFolder {
        val files = linkedMapOf<String, String>()
        val owned = mutableListOf<String>()
        var available = true
        var failWrite = false
        var failDelete = false
        override fun remember(tree: String) = available
        override fun release(tree: String) = Unit
        override fun hasAccess(tree: String) = available
        override suspend fun write(tree: String, name: String, data: String) {
            if (failWrite) throw IOException("unix path or private provider detail")
            files[name] = data
            owned += name
        }
        override suspend fun ownedDocuments(tree: String) = owned.toList()
        override suspend fun remove(tree: String, document: String) {
            if (failDelete) throw IOException("provider detail")
            files.remove(document)
            owned.remove(document)
        }
    }

    private companion object { const val DAY = 86_400_000L }
}
