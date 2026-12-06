package io.github.hermesgadget.zhop.core.diagnostics

import io.github.hermesgadget.zhop.core.model.HmsCatalogEntry
import io.github.hermesgadget.zhop.core.model.HmsExplanation
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.Json

/** Small, offline catalog. Matching never changes the displayed code or reported detail. */
class HmsCatalog private constructor(private val entries: Map<String, HmsCatalogEntry>) {
    fun lookup(code: String): HmsCatalogEntry? = normalize(code)?.let(entries::get)

    fun explain(message: PrinterMessage): HmsExplanation? {
        val raw = hmsTitle.matchEntire(message.title.trim())?.groupValues?.get(1) ?: return null
        return HmsExplanation(raw, message.detail, lookup(raw))
    }

    companion object {
        val EMPTY = HmsCatalog(emptyMap())
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): HmsCatalog = json.decodeFromString(CatalogSerializer, text)
    }

    // Decode pairs before constructing a map so literal duplicate JSON keys cannot disappear.
    private object CatalogSerializer : KSerializer<HmsCatalog> {
        private val entrySerializer = HmsCatalogEntry.serializer()
        private val mapSerializer = MapSerializer(String.serializer(), entrySerializer)
        override val descriptor = mapSerializer.descriptor

        override fun deserialize(decoder: Decoder): HmsCatalog = decoder.decodeStructure(descriptor) {
            val entries = mutableMapOf<String, HmsCatalogEntry>()
            while (true) {
                val keyIndex = decodeElementIndex(descriptor)
                if (keyIndex == CompositeDecoder.DECODE_DONE) break
                val raw = decodeStringElement(descriptor, keyIndex)
                val code = requireNotNull(normalize(raw)) { "Invalid HMS catalog key" }
                require(code !in entries) { "Duplicate HMS catalog code: $code" }
                val valueIndex = decodeElementIndex(descriptor)
                require(valueIndex == keyIndex + 1) { "Missing HMS catalog value" }
                entries[code] = decodeSerializableElement(descriptor, valueIndex, entrySerializer)
            }
            HmsCatalog(entries)
        }

        override fun serialize(encoder: Encoder, value: HmsCatalog) = mapSerializer.serialize(encoder, value.entries)
    }
}

private val hmsTitle = Regex("""HMS[\s_]+(.+)""", RegexOption.IGNORE_CASE)
private val codeFormat = Regex("""(?:[0-9a-f]{8}|[0-9a-f]{16}|[0-9a-f]{4}(?:[ _-][0-9a-f]{4}){1,3})""", RegexOption.IGNORE_CASE)

private fun normalize(raw: String): String? {
    val text = raw.trim().let { hmsTitle.matchEntire(it)?.groupValues?.get(1) ?: it }
        .let { if (it.startsWith("0x", ignoreCase = true)) it.drop(2) else it }
    if (!codeFormat.matches(text)) return null
    return text.filter { it != ' ' && it != '_' && it != '-' }.uppercase().takeIf { it.length == 8 || it.length == 16 }
}

/** Only describe states we recognize. Keep the firmware's text for the actual reason. */
fun moonrakerErrorAdvice(message: PrinterMessage): String? {
    if (message.severity == PrinterMessage.Severity.INFO) return null
    return when (message.title) {
        "Klipper shutdown" -> "Klipper shut down the printer. Check the reported reason on the printer before trying another print."
        "Klipper error" -> "Klipper reported a problem. Check the printer's status and the reported reason before continuing."
        "Print error" -> "The print could not continue. Check the cause reported by the printer and inspect the current job."
        else -> null
    }
}
