package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.gcode.GcodePreview
import kotlin.math.roundToInt

@Composable
fun GcodeViewerDialog(
    fileName: String,
    preview: GcodePreview?,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
) {
    var layer by remember(preview) { mutableIntStateOf((preview?.layerCount ?: 1) - 1) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fileName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (preview != null) {
                            Text(
                                if (preview.truncated) {
                                    stringResource(R.string.printer_gcode_stats_truncated, preview.layerCount, preview.segments.size)
                                } else {
                                    stringResource(R.string.printer_gcode_stats, preview.layerCount, preview.segments.size)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.common_close)) }
                }
                when {
                    loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(error, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    preview == null -> Unit
                    else -> GcodePreviewBody(preview, layer, { layer = it }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GcodePreviewBody(
    preview: GcodePreview,
    layer: Int,
    onLayerChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleLayer = layer.coerceIn(0, preview.layerCount - 1)
    val fadedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val layerColor = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
    ) {
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val spanX = (preview.maxX - preview.minX).coerceAtLeast(1f)
            val spanY = (preview.maxY - preview.minY).coerceAtLeast(1f)
            val scale = minOf(size.width / spanX, size.height / spanY) * 0.92f
            val centerX = (preview.minX + preview.maxX) / 2f
            val centerY = (preview.minY + preview.maxY) / 2f
            val allPath = Path()
            val layerPath = Path()
            preview.segments.forEach { segment ->
                if (segment.layer > visibleLayer) return@forEach
                val startX = size.width / 2f + (segment.x1 - centerX) * scale
                val startY = size.height / 2f - (segment.y1 - centerY) * scale
                val endX = size.width / 2f + (segment.x2 - centerX) * scale
                val endY = size.height / 2f - (segment.y2 - centerY) * scale
                if (segment.layer == visibleLayer) {
                    layerPath.moveTo(startX, startY)
                    layerPath.lineTo(endX, endY)
                } else {
                    allPath.moveTo(startX, startY)
                    allPath.lineTo(endX, endY)
                }
            }
            drawPath(allPath, fadedColor, style = Stroke(width = 1f))
            drawPath(layerPath, layerColor, style = Stroke(width = 1.6f))
        }
    }
    Text(stringResource(R.string.printer_gcode_layer, visibleLayer + 1, preview.layerCount), style = MaterialTheme.typography.labelLarge)
    if (preview.layerCount > 1) {
        Slider(
            value = visibleLayer.toFloat(),
            onValueChange = { onLayerChange(it.roundToInt()) },
            valueRange = 0f..(preview.layerCount - 1).toFloat(),
            steps = (preview.layerCount - 2).coerceAtLeast(0),
        )
    }
    Text(
        stringResource(R.string.printer_gcode_layer_hint),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
