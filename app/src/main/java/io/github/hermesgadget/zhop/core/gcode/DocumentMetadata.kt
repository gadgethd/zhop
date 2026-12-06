package io.github.hermesgadget.zhop.core.gcode

import io.github.hermesgadget.zhop.core.model.PrintMetadata
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.ext.DefaultHandler2

/** A bounded inspection is not validation of the whole print. Unknown values are left null. */
data class DocumentMetadata(val metadata: PrintMetadata = PrintMetadata(), val issue: Issue? = null) {
    enum class Issue { INVALID_FILE, LIMIT_REACHED, UNREADABLE }

    companion object {
        const val MAX_GCODE_BYTES = 2 * 1024 * 1024

        /** Reads from the supplied stream without closing it or opening any external resources. */
        fun read(fileName: String, input: InputStream): DocumentMetadata = try {
            when {
                fileName.endsWith(".3mf", ignoreCase = true) -> readArchive(input)
                fileName.endsWith(".gcode", ignoreCase = true) -> {
                    val prefix = readPrefix(input, MAX_GCODE_BYTES)
                    if (prefix.bytes.isEmpty()) DocumentMetadata(issue = Issue.INVALID_FILE)
                    else DocumentMetadata(parseComments(prefix), Issue.LIMIT_REACHED.takeIf { prefix.capped })
                }
                else -> DocumentMetadata(issue = Issue.INVALID_FILE)
            }
        } catch (_: IOException) {
            DocumentMetadata(issue = Issue.UNREADABLE)
        }
    }
}

private const val MAX_XML_BYTES = 256 * 1024
private const val MAX_ARCHIVE_BYTES = 8 * 1024 * 1024
private const val MAX_ARCHIVE_ENTRIES = 128

private data class Prefix(val bytes: ByteArray, val capped: Boolean)

private fun readPrefix(input: InputStream, limit: Int): Prefix {
    val output = ByteArrayOutputStream()
    val read = transferPrefix(input, limit) { bytes, size -> output.write(bytes, 0, size) }
    return Prefix(output.toByteArray(), read == limit)
}

private inline fun transferPrefix(input: InputStream, limit: Int, consume: (ByteArray, Int) -> Unit): Int {
    val buffer = ByteArray(8192)
    var total = 0
    while (total < limit) {
        val count = input.read(buffer, 0, minOf(buffer.size, limit - total))
        if (count <= 0) break
        consume(buffer, count)
        total += count
    }
    return total
}

private class ArchiveInput(input: InputStream, var remaining: Int = MAX_ARCHIVE_BYTES) : FilterInputStream(input) {
    override fun read(): Int {
        if (remaining == 0) return -1
        val byte = super.read()
        if (byte != -1) remaining--
        return byte
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining == 0) return -1
        return super.read(b, off, minOf(len, remaining)).also { if (it > 0) remaining -= it }
    }

    override fun close() = Unit // ZipInputStream releases its inflater, not the caller's stream.
}

private fun readArchive(input: InputStream): DocumentMetadata {
    val source = ArchiveInput(input)
    var expandedRemaining = MAX_ARCHIVE_BYTES
    var plate: Prefix? = null
    var sliceInfo: Prefix? = null
    var capped = false
    // A .3mf by itself can be an unsliced model. Only the plate the current start flow uses is checked.
    try {
        ZipInputStream(source).use { zip ->
            for (index in 0 until MAX_ARCHIVE_ENTRIES) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && entry.name.equals("Metadata/plate_1.gcode", ignoreCase = true) && plate == null) {
                    plate = readPrefix(zip, minOf(DocumentMetadata.MAX_GCODE_BYTES, expandedRemaining))
                    expandedRemaining -= plate.bytes.size
                } else if (!entry.isDirectory && entry.name.equals("Metadata/slice_info.config", ignoreCase = true) && sliceInfo == null) {
                    sliceInfo = readPrefix(zip, minOf(MAX_XML_BYTES, expandedRemaining))
                    expandedRemaining -= sliceInfo.bytes.size
                }
                if (plate != null && sliceInfo != null) break
                // Advancing a streaming ZIP implicitly inflates the rest of the entry. Drain it within the budget instead.
                val skipped = transferPrefix(zip, expandedRemaining) { _, _ -> }
                expandedRemaining -= skipped
                if (expandedRemaining == 0 || source.remaining == 0 || index == MAX_ARCHIVE_ENTRIES - 1) {
                    capped = true
                    break
                }
            }
        }
    } catch (_: java.util.zip.ZipException) {
        return DocumentMetadata(issue = if (source.remaining == 0) DocumentMetadata.Issue.LIMIT_REACHED
            else DocumentMetadata.Issue.INVALID_FILE)
    } catch (e: java.io.EOFException) {
        if (source.remaining != 0) return DocumentMetadata(issue = DocumentMetadata.Issue.INVALID_FILE)
        capped = true
    }
    val limited = capped || source.remaining == 0 || plate?.capped == true || sliceInfo?.capped == true
    if (!limited && (plate == null || plate.bytes.isEmpty())) {
        return DocumentMetadata(issue = DocumentMetadata.Issue.INVALID_FILE)
    }
    val gcode = plate?.let(::parseComments) ?: PrintMetadata()
    val xml = sliceInfo?.takeUnless { it.capped }?.let { parseSliceInfo(it.bytes) }
    return DocumentMetadata(
        metadata = PrintMetadata(
            materials = xml?.materials ?: gcode.materials,
            nozzleDiameterMm = xml?.nozzleDiameterMm ?: gcode.nozzleDiameterMm,
            nozzleTemperaturesC = xml?.nozzleTemperaturesC ?: gcode.nozzleTemperaturesC,
            bedTemperatureC = xml?.bedTemperatureC ?: gcode.bedTemperatureC,
            filamentGrams = xml?.filamentGrams ?: gcode.filamentGrams,
            layerCount = xml?.layerCount ?: gcode.layerCount,
        ),
        issue = DocumentMetadata.Issue.LIMIT_REACHED.takeIf { limited },
    )
}

private val settingComment = Regex("""^\s*;\s*([^=:]+?)\s*[:=]\s*(.*?)\s*$""")
private val listSeparator = Regex("[,;]")

private fun parseComments(prefix: Prefix): PrintMetadata {
    val values = mutableMapOf<String, String>()
    val text = prefix.bytes.decodeToString().removePrefix("\uFEFF")
    val completeLines = if (prefix.capped) text.substringBeforeLast('\n', "") else text
    for (line in completeLines.lineSequence()) {
        // Avoid running a regex over long text or thumbnail comments.
        if (line.length > 4096 || !line.trimStart().startsWith(';')) continue
        val (key, value) = settingComment.matchEntire(line)?.destructured ?: continue
        values[key.lowercase()] = value
    }
    return parseSettings(values)
}

private fun parseSettings(values: Map<String, String>): PrintMetadata {
    fun value(vararg keys: String) = keys.firstNotNullOfOrNull { values[it] }
    return PrintMetadata(
        materials = value("filament_type", "filament type")?.let { list(it, ::material)?.toSet() },
        nozzleDiameterMm = value("nozzle_diameter", "nozzle_diameters", "nozzle diameter")
            ?.let { list(it, ::positive)?.distinct()?.singleOrNull() },
        nozzleTemperaturesC = value("nozzle_temperature", "temperature", "nozzle temperature", "first_layer_temperature")
            ?.let { list(it, ::nonnegativeInt)?.toSet() },
        bedTemperatureC = value("bed_temperature", "bed temperature", "first_layer_bed_temperature")
            ?.let { list(it, ::nonnegativeInt)?.maxOrNull() },
        filamentGrams = value("total filament used [g]", "filament used [g]", "filament used[g]", "used_g")
            ?.let { list(it, ::nonnegative)?.sum()?.takeIf(Double::isFinite) },
        layerCount = value("total layer number", "total layers", "layer_count", "layer count")
            ?.toIntOrNull()?.takeIf { it > 0 },
    )
}

private fun <T> list(value: String, parse: (String) -> T?): List<T>? =
    value.split(listSeparator).map { parse(it.trim().removeSurrounding("\"")) ?: return null }

private fun material(value: String): String? = value.trim().takeIf {
    it.length in 1..64 && it.any(Char::isLetterOrDigit) && it.none(Char::isISOControl) &&
        it.lowercase() !in setOf("unknown", "undefined", "n/a", "none", "null")
}?.uppercase()

private fun nonnegative(value: String) = value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
private fun positive(value: String) = nonnegative(value)?.takeIf { it > 0 }
private fun nonnegativeInt(value: String) = value.toIntOrNull()?.takeIf { it >= 0 }

private fun parseSliceInfo(bytes: ByteArray): PrintMetadata? {
    var depth = 0
    var plateDepth: Int? = null
    val values = mutableMapOf<String, String>()
    val materials = mutableListOf<String?>()
    val grams = mutableListOf<Double?>()
    var result: PrintMetadata? = null
    var matched = false
    val handler = object : DefaultHandler2() {
        override fun startDTD(name: String?, publicId: String?, systemId: String?) {
            throw SAXException("DTD is not supported in slice metadata")
        }

        override fun error(e: SAXParseException): Unit = throw e
        override fun fatalError(e: SAXParseException): Unit = throw e

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            depth++
            val parentPlate = plateDepth
            if (parentPlate == null && qName == "plate") {
                plateDepth = depth
                values.clear()
                materials.clear()
                grams.clear()
            } else if (parentPlate != null && depth == parentPlate + 1) {
                when (qName) {
                    "metadata" -> {
                        val key = attrs.getValue("key")
                        val value = attrs.getValue("value")
                        if (key != null && value != null) values[key.lowercase()] = value.trim()
                    }
                    "filament" -> {
                        materials += attrs.getValue("type")?.let(::material)
                        grams += attrs.getValue("used_g")?.let(::nonnegative)
                    }
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            if (depth == plateDepth) {
                if (values["index"] == "1") {
                    if (matched) throw SAXException("Duplicate plate index")
                    matched = true
                    val settings = parseSettings(values)
                    result = settings.copy(
                        materials = materials.filterNotNull().toSet().takeIf { it.isNotEmpty() && null !in materials }
                            ?: settings.materials,
                        filamentGrams = grams.filterNotNull().sum()
                            .takeIf { grams.isNotEmpty() && null !in grams && it.isFinite() } ?: settings.filamentGrams,
                    )
                }
                plateDepth = null
            }
            depth--
        }
    }
    return try {
        val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.setEntityResolver { _, _ -> throw SAXException("External entities are not supported") }
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.parse(InputSource(bytes.inputStream()))
        result
    } catch (_: SAXException) {
        null // Unrecognized optional XML: keep any plate comments instead.
    } catch (_: ParserConfigurationException) {
        null
    } catch (_: IOException) {
        null
    }
}
