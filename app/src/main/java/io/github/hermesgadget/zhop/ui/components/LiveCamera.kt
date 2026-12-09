package io.github.hermesgadget.zhop.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.net.LanHttp
import io.github.hermesgadget.zhop.core.net.PrivateNetworkInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

@Composable
fun LiveCamera(
    streamUrl: String?,
    snapshotUrl: String?,
    modifier: Modifier = Modifier,
    rotationDegrees: Int = 0,
    flipHorizontal: Boolean = false,
    flipVertical: Boolean = false,
    contentDescription: String? = null,
    temperatureOverlay: String? = null,
) {
    var frame by remember(streamUrl) { mutableStateOf<Bitmap?>(null) }
    var live by remember(streamUrl) { mutableStateOf(false) }

    LaunchedEffect(streamUrl) {
        if (streamUrl == null) return@LaunchedEffect
        while (isActive) {
            try {
                MjpegStream.frames(streamUrl).collect { bitmap ->
                    frame = bitmap
                    live = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                live = false
            }
            live = false
            delay(5_000)
        }
    }

    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val image = frame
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
            if (live) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                ) {
                    Text(stringResource(R.string.components_live_badge), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
        } else {
            NetworkImage(
                url = snapshotUrl,
                modifier = Modifier.matchParentSize(),
                contentDescription = contentDescription,
                rotationDegrees = rotationDegrees,
                flipHorizontal = flipHorizontal,
                flipVertical = flipVertical,
            )
        }
        if (temperatureOverlay != null) {
            CameraTemperatureBadge(temperatureOverlay, Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
    }
}

@Composable
internal fun CameraTemperatureBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.72f),
        contentColor = Color.White,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

private object MjpegStream {
    private val client = LanHttp.configure(
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS),
    ).addNetworkInterceptor(PrivateNetworkInterceptor()).build()

    fun frames(url: String): Flow<Bitmap> = flow {
        val call = client.newCall(Request.Builder().url(url).build())
        currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        val response = call.execute()
        response.use {
            if (!it.isSuccessful) throw IOException("Camera stream HTTP ${it.code}")
            val source = it.body?.source() ?: throw IOException("Camera stream closed")
            val boundary = it.header("Content-Type")
                ?.substringAfter("boundary=", "frame")
                ?.trim()
                ?.trim('"')
                ?.ifBlank { "frame" }
                ?: "frame"
            while (currentCoroutineContext().isActive) {
                var line = source.readUtf8Line() ?: break
                while (!line.startsWith("--$boundary")) {
                    line = source.readUtf8Line() ?: return@flow
                }
                var contentLength = -1L
                while (true) {
                    val header = source.readUtf8Line() ?: return@flow
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = header.substringAfter(':').trim().toLongOrNull() ?: -1L
                    }
                }
                if (contentLength <= 0 || contentLength > 20_000_000L) {
                    throw IOException("Unsupported MJPEG frame")
                }
                val bytes = source.readByteArray(contentLength)
                val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: continue
                emit(bitmap)
            }
        }
    }.flowOn(Dispatchers.IO)
}
