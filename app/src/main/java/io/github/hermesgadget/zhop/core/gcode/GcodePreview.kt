package io.github.hermesgadget.zhop.core.gcode

import kotlin.math.max
import kotlin.math.min
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

data class GcodeSegment(
    val layer: Int,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
)

data class GcodePreview(
    val segments: List<GcodeSegment> = emptyList(),
    val layerCount: Int = 0,
    val minX: Float = 0f,
    val minY: Float = 0f,
    val maxX: Float = 0f,
    val maxY: Float = 0f,
    val truncated: Boolean = false,
) {
    val isEmpty: Boolean get() = segments.isEmpty()
}

private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0
    while (total < maxBytes) {
        val read = input.read(buffer, 0, min(buffer.size, maxBytes - total))
        if (read < 0) break
        output.write(buffer, 0, read)
        total += read
    }
    return output.toByteArray()
}

/**
 * Pulls the plate G-code out of a Bambu/Orca `.gcode.3mf` archive.
 * Prefers `Metadata/plate_1.gcode`, then any `.gcode` entry.
 */
fun extractGcodeFrom3mf(bytes: ByteArray, maxBytes: Int = 40 * 1024 * 1024): String? {
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entry = zip.nextEntry
        var fallback: String? = null
        while (entry != null) {
            val name = entry.name.lowercase()
            if (!entry.isDirectory && name.endsWith(".gcode") && (entry.size < 0 || entry.size <= maxBytes.toLong())) {
                val text = readLimited(zip, maxBytes).decodeToString()
                if (name.endsWith("metadata/plate_1.gcode")) return text
                if (fallback == null) fallback = text
            }
            entry = zip.nextEntry
        }
        return fallback
    }
}

/**
 * Extracts XY toolpaths from a Klipper/Marlin style G-code file.
 * Only extruding moves become segments; travel moves still update the head position.
 * Arcs (G2/G3) are ignored, which is safe for the common slic3r/prusa/orca output that
 * emits them just for arcs and still emits G1 for straight walls.
 */
fun parseGcode(text: String, maxSegments: Int = 250_000): GcodePreview {
    var absolutePosition = true
    var absoluteExtruder = true
    var x = 0f
    var y = 0f
    var z = 0f
    var e = 0f
    var layer = -1
    var lastLayerZ = Float.NaN
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var truncated = false
    val segments = ArrayList<GcodeSegment>()

    fun appendSegment(startX: Float, startY: Float, endX: Float, endY: Float) {
        if (segments.size >= maxSegments) {
            truncated = true
            return
        }
        segments += GcodeSegment(layer.coerceAtLeast(0), startX, startY, endX, endY)
        minX = min(minX, startX).coerceAtMost(endX)
        minY = min(minY, startY).coerceAtMost(endY)
        maxX = max(maxX, startX).coerceAtLeast(endX)
        maxY = max(maxY, startY).coerceAtLeast(endY)
    }

    for (rawLine in text.lineSequence()) {
        if (truncated) break
        val line = rawLine.substringBefore(';').trim()
        if (line.isEmpty()) continue
        val tokens = line.split(' ', '\t').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) continue
        when (tokens[0].uppercase()) {
            "G90" -> absolutePosition = true
            "G91" -> absolutePosition = false
            "M82" -> absoluteExtruder = true
            "M83" -> absoluteExtruder = false
            "G92" -> {
                tokens.drop(1).forEach { token ->
                    val value = token.drop(1).toFloatOrNull() ?: return@forEach
                    when (token.first().uppercaseChar()) {
                        'X' -> x = value
                        'Y' -> y = value
                        'Z' -> z = value
                        'E' -> e = value
                    }
                }
            }
            "G0", "G1" -> {
                var nextX = x
                var nextY = y
                var nextZ = z
                var nextE = e
                var hasE = false
                tokens.drop(1).forEach { token ->
                    val value = token.drop(1).toFloatOrNull() ?: return@forEach
                    when (token.first().uppercaseChar()) {
                        'X' -> nextX = if (absolutePosition) value else x + value
                        'Y' -> nextY = if (absolutePosition) value else y + value
                        'Z' -> nextZ = if (absolutePosition) value else z + value
                        'E' -> {
                            hasE = true
                            nextE = if (absoluteExtruder) value else e + value
                        }
                    }
                }
                if (nextZ != z) {
                    if (lastLayerZ.isNaN() || nextZ > lastLayerZ + 0.001f) {
                        layer += 1
                        lastLayerZ = nextZ
                    }
                }
                if (hasE && nextE > e && (x != nextX || y != nextY)) {
                    appendSegment(x, y, nextX, nextY)
                }
                x = nextX
                y = nextY
                z = nextZ
                e = nextE
            }
        }
    }

    if (segments.isEmpty()) {
        return GcodePreview()
    }
    return GcodePreview(
        segments = segments,
        layerCount = max(layer + 1, 1),
        minX = minX,
        minY = minY,
        maxX = maxX,
        maxY = maxY,
        truncated = truncated,
    )
}
