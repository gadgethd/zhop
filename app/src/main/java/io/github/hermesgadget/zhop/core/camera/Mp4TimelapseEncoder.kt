package io.github.hermesgadget.zhop.core.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import java.io.File
import java.io.IOException
import kotlin.math.min

internal class Mp4TimelapseEncoder private constructor(
    private val codec: MediaCodec,
    private val muxer: MediaMuxer,
    private val maxBytes: Long,
) : TimelapseEncoder {
    private val canvasBitmap = createBitmap(WIDTH, HEIGHT)
    private val canvas = Canvas(canvasBitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(WIDTH * HEIGHT)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var queued = 0L
    private var written = 0L
    private var sampleBytes = 0L
    private var capped = false

    override fun append(frame: TimelapseSample.Frame): Boolean {
        val bitmap = decode(frame.bytes) ?: return false
        try {
            draw(bitmap, frame)
        } finally {
            bitmap.recycle()
        }
        val input = nextInput()
        val image = codec.getInputImage(input) ?: throw IOException("Video encoder has no writable YUV image")
        // MediaCodec owns the image; queueing the buffer invalidates the planes.
        fillYuv(image.planes)
        codec.queueInputBuffer(input, 0, WIDTH * HEIGHT * 3 / 2, presentationTimeUs(), 0)
        queued++
        while (drainOne(0) == Drain.MORE) { /* Drain available output between captures. */ }
        if (capped) throw TimelapseLimitReached()
        return true
    }

    override fun finish(): Boolean {
        if (queued == 0L) return false
        codec.queueInputBuffer(nextInput(), 0, 0, presentationTimeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val deadline = System.nanoTime() + CODEC_TIMEOUT_NS
        while (drainOne(10_000) != Drain.END) {
            if (System.nanoTime() >= deadline) throw IOException("Timed out finalizing timelapse")
        }
        if (written == 0L && capped) throw TimelapseLimitReached()
        if (written == 0L) return false
        muxer.stop()
        return true
    }

    override fun close() {
        try {
            codec.release()
        } finally {
            try {
                muxer.release()
            } finally {
                canvasBitmap.recycle()
            }
        }
    }

    private fun presentationTimeUs() = queued * 1_000_000L / FPS

    private fun nextInput(): Int {
        val deadline = System.nanoTime() + CODEC_TIMEOUT_NS
        do {
            val input = codec.dequeueInputBuffer(10_000)
            if (input >= 0) return input
            drainOne(0)
        } while (System.nanoTime() < deadline)
        throw IOException("Timed out waiting for video encoder")
    }

    private enum class Drain { WAIT, MORE, END }

    private fun drainOne(timeoutUs: Long): Drain {
        when (val output = codec.dequeueOutputBuffer(info, timeoutUs)) {
            MediaCodec.INFO_TRY_AGAIN_LATER -> return Drain.WAIT
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            }
            else -> if (output >= 0) {
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && !capped) {
                        // Reserve room for the MP4 header and sample tables before writing payload.
                        val overhead = 64 * 1024 + 128 * (written + 1)
                        if (info.size + overhead > maxBytes - sampleBytes) {
                            capped = true
                        } else {
                            val data = codec.getOutputBuffer(output) ?: throw IOException("Video output missing")
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            muxer.writeSampleData(track, data, info)
                            sampleBytes += info.size
                            written++
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return Drain.END
                } finally {
                    codec.releaseOutputBuffer(output, false)
                }
            }
        }
        return Drain.MORE
    }

    private fun draw(bitmap: Bitmap, frame: TimelapseSample.Frame) {
        val rotation = Math.floorMod(frame.rotation, 360)
        val swap = rotation == 90 || rotation == 270
        val scale = min(
            WIDTH.toFloat() / if (swap) bitmap.height else bitmap.width,
            HEIGHT.toFloat() / if (swap) bitmap.width else bitmap.height,
        )
        canvas.drawColor(Color.BLACK)
        canvas.withSave {
            translate(WIDTH / 2f, HEIGHT / 2f)
            rotate(rotation.toFloat())
            scale(if (frame.flipH) -scale else scale, if (frame.flipV) -scale else scale)
            drawBitmap(bitmap, -bitmap.width / 2f, -bitmap.height / 2f, paint)
        }
        canvasBitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
    }

    private fun fillYuv(planes: Array<Image.Plane>) {
        // YUV_420_888 planes may be planar or interleaved and have padded rows.
        val (y, u, v) = planes
        val yBuffer = y.buffer
        val uBuffer = u.buffer
        val vBuffer = v.buffer
        for (row in 0 until HEIGHT) {
            for (col in 0 until WIDTH) {
                val pixel = pixels[row * WIDTH + col]
                val r = pixel shr 16 and 255
                val g = pixel shr 8 and 255
                val b = pixel and 255
                yBuffer.put(row * y.rowStride + col * y.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
                if (row % 2 == 0 && col % 2 == 0) {
                    uBuffer.put(row / 2 * u.rowStride + col / 2 * u.pixelStride, (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte())
                    vBuffer.put(row / 2 * v.rowStride + col / 2 * v.pixelStride, (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte())
                }
            }
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1_280) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val WIDTH = 640
        private const val HEIGHT = 368
        private const val FPS = 12
        private const val CODEC_TIMEOUT_NS = 2_000_000_000L

        fun open(output: File, maxBytes: Long): TimelapseEncoder {
            if (maxBytes <= 64 * 1024) throw TimelapseLimitReached()
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                setInteger(MediaFormat.KEY_BIT_RATE, 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            var muxer: MediaMuxer? = null
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                return Mp4TimelapseEncoder(codec, muxer, maxBytes)
            } catch (e: Exception) {
                runCatching { muxer?.release() }
                runCatching { codec.release() }
                throw e
            }
        }
    }
}
