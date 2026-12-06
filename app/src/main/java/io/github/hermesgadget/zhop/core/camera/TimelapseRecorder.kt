package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.TimelapsePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal sealed interface TimelapseSample {
    data class Frame(
        val bytes: ByteArray,
        val rotation: Int = 0,
        val flipH: Boolean = false,
        val flipV: Boolean = false,
    ) : TimelapseSample
    data object Missing : TimelapseSample
    data object Paused : TimelapseSample
}

internal enum class TimelapseStop { DISABLED, CAMERA_LOST, STORAGE_LIMIT, ALREADY_RECORDING, FAILED }
internal class TimelapseLimitReached : IOException()

internal interface TimelapseEncoder : Closeable {
    /** False means an undecodable frame; no pixels were queued. */
    fun append(frame: TimelapseSample.Frame): Boolean
    /** Returns true only after the container has been finalized with video samples. */
    fun finish(): Boolean
}

/** One capture per invocation. Call off the main thread; cancel the coroutine to save and stop. */
internal class TimelapseRecorder(
    private val store: TimelapseStore,
    private val openEncoder: (File, Long) -> TimelapseEncoder,
) {
    suspend fun record(
        printerId: String,
        preferences: TimelapsePreferences,
        sample: suspend () -> TimelapseSample,
    ): TimelapseStop {
        if (!preferences.enabled) return TimelapseStop.DISABLED
        val slot = try {
            store.begin(printerId, preferences)
        } catch (_: TimelapseLimitReached) {
            return TimelapseStop.STORAGE_LIMIT
        } catch (_: TimelapseInUse) {
            return TimelapseStop.ALREADY_RECORDING
        } catch (_: Exception) {
            return TimelapseStop.FAILED
        }
        var stop = TimelapseStop.CAMERA_LOST
        var encoder: TimelapseEncoder? = null
        var discard = false
        try {
            var missed = 0
            while (missed < 3) {
                currentCoroutineContext().ensureActive()
                val next = sample()
                currentCoroutineContext().ensureActive()
                when (next) {
                    is TimelapseSample.Frame -> {
                        val sink = encoder ?: openEncoder(slot.partial, slot.budget).also { encoder = it }
                        missed = if (sink.append(next)) 0 else missed + 1
                        if (slot.partial.length() > slot.budget) throw TimelapseLimitReached()
                    }
                    TimelapseSample.Missing -> missed++
                    TimelapseSample.Paused -> missed = 0
                }
                if (missed < 3) delay(preferences.sampleIntervalSeconds * 1_000L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: TimelapseLimitReached) {
            stop = TimelapseStop.STORAGE_LIMIT
        } catch (_: Exception) {
            discard = true
            stop = TimelapseStop.FAILED
        } finally {
            // Synchronous finalization still runs in a cancelled scope. The partial is never playable/listed.
            var publish = false
            try {
                if (!discard) publish = encoder?.finish() == true
            } catch (_: Exception) {
                stop = TimelapseStop.FAILED
            } finally {
                try {
                    encoder?.close()
                } catch (_: Exception) {
                    publish = false
                    stop = TimelapseStop.FAILED
                } finally {
                    try {
                        store.end(slot, publish)
                    } catch (_: TimelapseLimitReached) {
                        stop = TimelapseStop.STORAGE_LIMIT
                    } catch (_: Exception) {
                        stop = TimelapseStop.FAILED
                    }
                }
            }
        }
        return stop
    }
}

private class TimelapseInUse : IOException()

internal class TimelapseStore(private val root: File) {
    internal data class Slot(val partial: File, val budget: Long)

    fun list(printerId: String): List<File> = synchronized(lock) {
        clips(directory(printerId))
    }

    fun delete(printerId: String, clipName: String): Boolean = synchronized(lock) {
        if (!clipName.matches(clipPattern)) return@synchronized false
        val clip = File(directory(printerId), clipName)
        clip.isFile && clip.delete()
    }

    internal fun begin(printerId: String, preferences: TimelapsePreferences): Slot = synchronized(lock) {
        val directory = directory(printerId)
        if (directory in active) throw TimelapseInUse()
        val clips = clips(directory)
        val budget = preferences.maxStorageBytes - clips.sumOf(File::length)
        if (clips.size >= preferences.retentionCount || budget <= 0) throw TimelapseLimitReached()
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Timelapse directory unavailable")
        val partial = File(directory, "${System.currentTimeMillis()}-${UUID.randomUUID()}.partial")
        active += directory
        Slot(partial, budget)
    }

    internal fun end(slot: Slot, publish: Boolean) = synchronized(lock) {
        try {
            if (publish && slot.partial.length() > 0L) {
                if (slot.partial.length() > slot.budget) throw TimelapseLimitReached()
                val output = File(slot.partial.parentFile, "${slot.partial.nameWithoutExtension}.mp4")
                if (!slot.partial.renameTo(output)) throw IOException("Could not save timelapse")
            }
        } finally {
            slot.partial.delete()
            active -= slot.partial.parentFile!!
        }
    }

    private fun directory(printerId: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(printerId.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(root.canonicalFile, key)
    }

    private fun clips(directory: File): List<File> = directory.listFiles()?.asSequence()
        ?.filter { it.isFile }
        ?.onEach { if (directory !in active && it.name.matches(partialPattern)) it.delete() }
        ?.filter { it.name.matches(clipPattern) }
        ?.sortedByDescending { it.name }
        ?.toList().orEmpty()

    private companion object {
        val lock = Any()
        val active = mutableSetOf<File>()
        const val idPattern = "[0-9]+-[a-f0-9-]{36}"
        val clipPattern = Regex("$idPattern\\.mp4")
        val partialPattern = Regex("$idPattern\\.partial")
    }
}
