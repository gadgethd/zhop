package io.github.hermesgadget.zhop.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.net.LanHttp
import io.github.hermesgadget.zhop.core.net.PrivateNetworkInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal object SnapshotLoader {
    private val client = LanHttp.configure(
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS),
    ).addNetworkInterceptor(PrivateNetworkInterceptor()).build()
    private val cache = object : LruCache<String, Bitmap>(24) {}

    suspend fun load(
        url: String,
        maxWidth: Int = 640,
        validateDetail: Boolean = true,
        useCache: Boolean = true,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "$url@$maxWidth@$validateDetail"
        if (useCache) cache.get(cacheKey)?.let { return@withContext it }
        runCatching {
            val bytes = if (url.startsWith("data:image/")) {
                val encoded = url.substringAfter(',', "")
                if (encoded.isBlank()) return@runCatching null
                Base64.decode(encoded, Base64.DEFAULT)
            } else {
                val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching null
                    response.body?.bytes() ?: return@runCatching null
                }
            }
            if (bytes.size < 200) return@runCatching null
            val isJpeg = bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
            val isPng = bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            if (!isJpeg && !isPng) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, maxWidth)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@runCatching null
            if (validateDetail && !decoded.hasImageDetail()) return@runCatching null
            decoded
        }.getOrNull()?.also { if (useCache) cache.put(cacheKey, it) }
    }

    private fun sampleSize(width: Int, maxWidth: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= maxWidth) sample *= 2
        return sample
    }

    private fun Bitmap.hasImageDetail(): Boolean {
        val small = this.scale(64, 40)
        val pixels = IntArray(64 * 40)
        small.getPixels(pixels, 0, 64, 0, 0, 64, 40)
        if (small !== this) small.recycle()
        val luma = DoubleArray(pixels.size) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        val mean = luma.average()
        val variance = luma.sumOf { (it - mean) * (it - mean) } / luma.size
        var edge = 0.0
        var edgeCount = 0
        for (y in 0 until 40) {
            for (x in 0 until 63) {
                edge += kotlin.math.abs(luma[y * 64 + x] - luma[y * 64 + x + 1])
                edgeCount++
            }
        }
        for (y in 0 until 39) {
            for (x in 0 until 64) {
                edge += kotlin.math.abs(luma[y * 64 + x] - luma[(y + 1) * 64 + x])
                edgeCount++
            }
        }
        val edgeMean = if (edgeCount == 0) 0.0 else edge / edgeCount
        return variance > 300.0 && edgeMean > 2.0
    }
}

@Composable
fun NetworkImage(
    url: String?,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    maxWidth: Int = 640,
    rotationDegrees: Int = 0,
    flipHorizontal: Boolean = false,
    flipVertical: Boolean = false,
    contentDescription: String? = null,
) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(url != null) }

    LaunchedEffect(url, live) {
        if (url == null) {
            loading = false
            return@LaunchedEffect
        }
        while (isActive) {
            val next = SnapshotLoader.load(url, maxWidth, validateDetail = false, useCache = false)
            loading = false
            if (next != null) {
                bitmap = next
                failed = false
            } else if (bitmap == null) {
                failed = true
            }
            delay(if (live) 1_500 else 8_000)
        }
    }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer {
                    val normalized = ((rotationDegrees % 360) + 360) % 360
                    rotationZ = normalized.toFloat()
                    val scale = if (normalized == 90 || normalized == 270) 1.8f else 1f
                    scaleX = if (flipHorizontal) -scale else scale
                    scaleY = if (flipVertical) -scale else scale
                },
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Outlined.VideocamOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    when {
                        url == null -> stringResource(R.string.components_no_camera)
                        loading -> stringResource(R.string.components_loading_camera)
                        failed -> stringResource(R.string.components_camera_unavailable)
                        else -> stringResource(R.string.components_camera)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    maxWidth: Int = 640,
    contentScale: ContentScale = ContentScale.Crop,
    contentDescription: String? = null,
) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        bitmap = SnapshotLoader.load(url, maxWidth, validateDetail = false)
    }

    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Icon(
                Icons.Outlined.Print,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(24.dp),
            )
        }
    }
}

