package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.WebcamConfig
import io.github.hermesgadget.zhop.core.net.LanHttp
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource
import okio.ByteString.Companion.decodeBase64
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** One bounded, uncached frame at a time. The recorder never owns or mutates the preview stream. */
internal object CameraFrameSource {
    private const val MAX_FRAME = 8L * 1024 * 1024
    private val client = LanHttp.client().newBuilder().callTimeout(5, TimeUnit.SECONDS).build()

    suspend fun sample(camera: WebcamConfig): TimelapseSample {
        val bytes = camera.snapshotUrl?.let { url ->
            if (url.startsWith("data:image/")) {
                // The built-in demo emits a data image; no network request is needed.
                val encoded = url.substringAfter(',', "")
                encoded.takeIf { it.length <= MAX_FRAME * 4 / 3 + 4 }
                    ?.decodeBase64()?.toByteArray()?.takeIf { it.size <= MAX_FRAME && it.isImage() }
            } else {
                requestFrame(url) { response ->
                    val body = response.body ?: return@requestFrame null
                    val source = body.source()
                    if (body.contentLength() > MAX_FRAME || source.request(MAX_FRAME + 1)) null
                    else source.readByteArray().takeIf { it.isImage() }
                }
            }
        } ?: camera.streamUrl?.let { requestFrame(it, ::mjpegFrame) }
        return if (bytes == null) TimelapseSample.Missing
        else TimelapseSample.Frame(bytes, camera.rotation, camera.flipH, camera.flipV)
    }

    private fun mjpegFrame(response: Response): ByteArray? {
        val boundary = response.header("Content-Type")?.split(';')?.drop(1)
            ?.firstOrNull { it.substringBefore('=').trim().equals("boundary", ignoreCase = true) }
            ?.substringAfter('=')?.trim()?.trim('"')?.takeIf { it.isNotEmpty() } ?: "frame"
        val source = response.body?.source() ?: return null
        val delimiter = "--$boundary"
        repeat(32) {
            val line = source.readUtf8LineStrict(1_024)
            if (line == "$delimiter--") return null
            if (line == delimiter || (boundary.startsWith("--") && line == boundary)) {
                return mjpegPayload(source)
            }
        }
        return null
    }

    private fun mjpegPayload(source: BufferedSource): ByteArray? {
        var size = 0L
        repeat(32) {
            val line = source.readUtf8LineStrict(1_024)
            if (line.isBlank()) return if (size in 1..MAX_FRAME) source.readByteArray(size).takeIf { it.isImage() } else null
            if (line.substringBefore(':').trim().equals("Content-Length", ignoreCase = true)) {
                size = line.substringAfter(':').trim().toLongOrNull() ?: return null
            }
        }
        return null
    }

    private suspend fun requestFrame(url: String, read: (Response) -> ByteArray?): ByteArray? {
        val request = try {
            Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resume(null)
                override fun onResponse(call: Call, response: Response) {
                    val bytes = response.use {
                        try {
                            if (it.isSuccessful) read(it) else null
                        } catch (_: Exception) {
                            null
                        }
                    }
                    continuation.resume(bytes)
                }
            })
        }
    }

    private fun ByteArray.isImage() = size >= 4 && (
        (this[0] == 0xff.toByte() && this[1] == 0xd8.toByte()) ||
            (this[0] == 0x89.toByte() && this[1] == 0x50.toByte() && this[2] == 0x4e.toByte() && this[3] == 0x47.toByte())
        )
}
