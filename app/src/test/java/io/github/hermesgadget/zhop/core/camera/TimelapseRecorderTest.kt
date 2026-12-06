package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.TimelapsePreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TimelapseRecorderTest {
    @get:Rule val folder = TemporaryFolder()

    private val enabled = TimelapsePreferences(enabled = true, sampleIntervalSeconds = 2)
    private val frame = TimelapseSample.Frame(byteArrayOf(1, 2, 3))
    private val root by lazy { folder.newFolder() }
    private val store by lazy { TimelapseStore(root) }
    private var finishes = 0
    private var closes = 0
    private fun recorder(owner: TimelapseStore = store) = TimelapseRecorder(owner) { file, _ ->
        object : TimelapseEncoder {
            override fun append(frame: TimelapseSample.Frame): Boolean {
                file.appendBytes(frame.bytes)
                return true
            }
            override fun finish(): Boolean { finishes++; return file.length() > 0 }
            override fun close() { closes++ }
        }
    }

    @Test fun disabledRecordingDoesNotSampleOrWrite() = runTest {
        val stop = recorder().record("p", enabled.copy(enabled = false)) { error("Camera sampled") }
        assertEquals(TimelapseStop.DISABLED, stop)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun samplesOnIntervalAndFinalizesWhenScopeStops() = runTest {
        val job = launch { recorder().record("p", enabled) { frame } }
        runCurrent()
        assertTrue(store.list("p").isEmpty())
        advanceTimeBy(4_000)
        runCurrent()
        job.cancelAndJoin()
        assertEquals(1, finishes)
        assertEquals(1, closes)
        assertArrayEquals(frame.bytes + frame.bytes + frame.bytes, store.list("p").single().readBytes())
        assertFalse(root.walk().any { it.extension == "partial" })
    }

    @Test fun cameraLossSavesAlreadyCapturedFrames() = runTest {
        var calls = 0
        val stop = recorder().record("p", enabled) {
            if (calls++ == 0) frame else TimelapseSample.Missing
        }
        assertEquals(TimelapseStop.CAMERA_LOST, stop)
        assertEquals(4, calls)
        assertArrayEquals(frame.bytes, store.list("p").single().readBytes())
    }

    @Test fun pausedPrintDoesNotCountAsCameraLossOrOpenEncoder() = runTest {
        var calls = 0
        val job = launch { recorder().record("p", enabled) { calls++; TimelapseSample.Paused } }
        advanceTimeBy(20_000)
        assertTrue(job.isActive)
        assertTrue(calls > 3)
        job.cancelAndJoin()
        assertEquals(0, finishes)
        assertTrue(store.list("p").isEmpty())
    }

    @Test fun existingClipsAreNotEvictedAtCountLimitAndDeleteFreesSlot() = runTest {
        val policy = enabled.copy(retentionCount = 1)
        val recorder = recorder()
        suspend fun save() {
            var first = true
            recorder.record("p", policy) { if (first) { first = false; frame } else TimelapseSample.Missing }
        }
        save()
        val clip = store.list("p").single()
        assertEquals(TimelapseStop.STORAGE_LIMIT, recorder.record("p", policy) { error("Camera sampled") })
        assertFalse(store.delete("q", clip.name))
        assertEquals(listOf(clip), store.list("p"))
        assertTrue(store.delete("p", clip.name))
        save()
        assertEquals(1, store.list("p").size)
    }

    @Test fun perPrinterQuotaIncludesSavedClips() = runTest {
        val policy = enabled.copy(maxStorageBytes = 3)
        val recorder = recorder()
        suspend fun save(printer: String) {
            var first = true
            recorder.record(printer, policy) { if (first) { first = false; frame } else TimelapseSample.Missing }
        }
        save("p")
        assertEquals(TimelapseStop.STORAGE_LIMIT, recorder.record("p", policy) { error("Camera sampled") })
        save("q")
        assertEquals(3L, store.list("p").single().length())
        assertEquals(3L, store.list("q").single().length())
    }

    @Test fun oversizedOrUnfinalizedFilesAreNotPublished() = runTest {
        val recorder = recorder()
        assertEquals(TimelapseStop.STORAGE_LIMIT, recorder.record("p", enabled.copy(maxStorageBytes = 2)) { frame })
        val broken = TimelapseRecorder(store) { file, _ ->
            object : TimelapseEncoder {
                override fun append(frame: TimelapseSample.Frame): Boolean {
                    file.appendBytes(frame.bytes)
                    return true
                }
                override fun finish(): Boolean = throw IOException("muxer failed")
                override fun close() { closes++ }
            }
        }
        val job = launch { broken.record("p", enabled) { frame } }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(store.list("p").isEmpty())
        assertFalse(root.walk().any { it.extension == "partial" })
        assertEquals(2, closes)
    }

    @Test fun concurrentInstancesCannotStartSecondRecordingForSamePrinter() = runTest {
        val job = launch { recorder().record("p", enabled) { frame } }
        runCurrent()
        val second = recorder(TimelapseStore(root))
        assertEquals(TimelapseStop.ALREADY_RECORDING, second.record("p", enabled) { error("Camera sampled") })
        job.cancelAndJoin()
        assertEquals(1, store.list("p").size)
    }

    @Test fun interruptedPartialIsReclaimedButExistingClipIsNotDeleted() = runTest {
        var first = true
        recorder().record("p", enabled) { if (first) { first = false; frame } else TimelapseSample.Missing }
        val saved = store.list("p").single()
        val abandoned = File(saved.parentFile, saved.nameWithoutExtension + ".partial").apply { writeBytes(frame.bytes) }
        assertEquals(listOf(saved), TimelapseStore(root).list("p"))
        assertFalse(abandoned.exists())
        assertFalse(store.delete("p", "../${saved.name}"))
        assertTrue(saved.exists())
    }

    @Test fun encoderLimitKeepsPreviouslyMuxedFrames() = runTest {
        val recorder = TimelapseRecorder(store) { file, _ ->
            object : TimelapseEncoder {
                override fun append(frame: TimelapseSample.Frame): Boolean {
                    if (file.exists()) throw TimelapseLimitReached()
                    file.writeBytes(frame.bytes)
                    return true
                }
                override fun finish() = true
                override fun close() = Unit
            }
        }
        assertEquals(TimelapseStop.STORAGE_LIMIT, recorder.record("p", enabled) { frame })
        assertArrayEquals(frame.bytes, store.list("p").single().readBytes())
    }
}
