package io.github.hermesgadget.zhop.ui.printer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.BedMesh
import io.github.hermesgadget.zhop.ui.components.SectionCard

@Composable
fun BedMeshCard(
    bedMesh: BedMesh?,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    SectionCard(stringResource(R.string.printer_bed_mesh)) {
        when {
            loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            bedMesh == null -> Text(
                stringResource(R.string.printer_bed_mesh_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            bedMesh.isEmpty -> EmptyMesh(bedMesh, onRefresh)
            else -> MeshHeatmap(bedMesh)
        }
    }
}

@Composable
private fun EmptyMesh(bedMesh: BedMesh, onRefresh: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (bedMesh.profileName == null && bedMesh.profiles.isEmpty()) {
                stringResource(R.string.printer_no_saved_mesh)
            } else {
                bedMesh.profileName?.let { stringResource(R.string.printer_bed_mesh_profile, it) }
                    ?: stringResource(R.string.printer_no_bed_mesh)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (bedMesh.profiles.isNotEmpty()) {
            Text(
                stringResource(R.string.printer_saved_profiles, bedMesh.profiles.joinToString()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onRefresh) { Text(stringResource(R.string.common_refresh)) }
    }
}

@Composable
private fun MeshHeatmap(bedMesh: BedMesh) {
    val matrix = bedMesh.matrix
    val values = matrix.flatten()
    val low = values.minOrNull() ?: 0f
    val high = values.maxOrNull() ?: 0f
    val cols = matrix.maxOf { it.size }.coerceAtLeast(1)
    val meshWidth = (bedMesh.meshMax.getOrNull(0) ?: 0f) - (bedMesh.meshMin.getOrNull(0) ?: 0f)
    val meshHeight = (bedMesh.meshMax.getOrNull(1) ?: 0f) - (bedMesh.meshMin.getOrNull(1) ?: 0f)
    val meshAspect = if (meshWidth > 0f && meshHeight > 0f) {
        (meshWidth / meshHeight).coerceIn(0.4f, 2.5f)
    } else {
        (cols.toFloat() / matrix.size.coerceAtLeast(1)).coerceIn(0.4f, 2.5f)
    }
    val meshImage = remember(matrix, low, high, meshAspect) { bedMeshImage(matrix, low, high, meshAspect) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            bedMesh.profileName?.let { stringResource(R.string.printer_bed_mesh_profile, it) } ?: stringResource(R.string.printer_live_mesh),
            style = MaterialTheme.typography.bodyMedium,
        )
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val meshHeightDp = (maxWidth / meshAspect).coerceAtMost(260.dp)
            val meshWidthDp = meshHeightDp * meshAspect
            Canvas(
                Modifier
                    .size(meshWidthDp, meshHeightDp)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                drawImage(
                    image = meshImage,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(meshImage.width, meshImage.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(
                        size.width.toInt().coerceAtLeast(1),
                        size.height.toInt().coerceAtLeast(1),
                    ),
                    filterQuality = FilterQuality.High,
                )
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            val zeroFraction = if (high > low) ((0f - low) / (high - low)).coerceIn(0f, 1f) else 0.5f
            drawRect(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to bedMeshColor(-1f),
                        zeroFraction to bedMeshColor(0f),
                        1f to bedMeshColor(1f),
                    ),
                ),
                size = size,
            )
            val zeroX = size.width * zeroFraction
            drawLine(
                color = Color.White.copy(alpha = 0.6f),
                start = Offset(zeroX, 0f),
                end = Offset(zeroX, size.height),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.printer_mesh_low, "%.3f".format(low)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.printer_mesh_high, "%.3f".format(high)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            if (meshWidth > 0f && meshHeight > 0f) {
                stringResource(
                    R.string.printer_mesh_dimensions,
                    "%.0f".format(meshWidth),
                    "%.0f".format(meshHeight),
                    cols,
                    matrix.size,
                    "%.3f".format(high - low),
                )
            } else {
                stringResource(R.string.printer_mesh_points, cols, matrix.size, "%.3f".format(high - low))
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (bedMesh.profiles.isNotEmpty()) {
            Text(
                stringResource(R.string.printer_saved_profiles, bedMesh.profiles.joinToString()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun meshValue(row: List<Float>, index: Int): Float =
    if (row.isEmpty()) 0f else row[index.coerceIn(0, row.lastIndex)]

private fun bedMeshColor(fraction: Float): Color {
    val t = fraction.coerceIn(-1f, 1f)
    return if (t < 0f) {
        lerp(Color(0xFF1E88E5), Color(0xFF37474F), 1f + t)
    } else {
        lerp(Color(0xFF37474F), Color(0xFFE53935), t)
    }
}

private fun bedMeshImage(matrix: List<List<Float>>, low: Float, high: Float, aspect: Float): ImageBitmap {
    val width = 240
    val height = (width / aspect).toInt().coerceIn(80, 480)
    val rows = matrix.size.coerceAtLeast(1)
    val cols = matrix.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val negativeSpan = kotlin.math.abs(low).coerceAtLeast(0.001f)
    val positiveSpan = high.coerceAtLeast(0.001f)
    val bitmap = createBitmap(width, height)
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val gy = if (rows > 1) y.toFloat() / (height - 1) * (rows - 1) else 0f
        val y0 = gy.toInt().coerceIn(0, rows - 1)
        val y1 = (y0 + 1).coerceAtMost(rows - 1)
        val ty = gy - y0
        val row0 = matrix.getOrNull(y0).orEmpty()
        val row1 = matrix.getOrNull(y1).orEmpty()
        for (x in 0 until width) {
            val gx = if (cols > 1) x.toFloat() / (width - 1) * (cols - 1) else 0f
            val x0 = gx.toInt().coerceIn(0, cols - 1)
            val x1 = (x0 + 1).coerceAtMost(cols - 1)
            val tx = gx - x0
            val top = meshValue(row0, x0) * (1f - tx) + meshValue(row0, x1) * tx
            val bottom = meshValue(row1, x0) * (1f - tx) + meshValue(row1, x1) * tx
            val value = top * (1f - ty) + bottom * ty
            val fraction = if (value < 0f) {
                (value / negativeSpan).coerceIn(-1f, 0f)
            } else {
                (value / positiveSpan).coerceIn(0f, 1f)
            }
            pixels[y * width + x] = bedMeshColor(fraction).toArgb()
        }
    }
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap.asImageBitmap()
}
