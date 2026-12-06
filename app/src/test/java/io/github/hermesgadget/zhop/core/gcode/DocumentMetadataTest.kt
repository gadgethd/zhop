package io.github.hermesgadget.zhop.core.gcode

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class DocumentMetadataTest {
    @Test fun `slicer comments carry multi-material values and units`() {
        val result = read("job.GCODE", """
            ; filament_type = PLA; PETG
            ; nozzle_diameter = 0.4,0.4
            ; nozzle_temperature = 215,245
            ; bed_temperature = 70,70
            ; filament used [g] = 10.5, 2.5
            ; total layer number: 55
            G1 X12 Y3 E0.5
        """.trimIndent().toByteArray())
        val m = result.metadata
        assertEquals(setOf("PLA", "PETG"), m.materials)
        assertEquals(0.4, m.nozzleDiameterMm!!, 0.0)
        assertEquals(setOf(215, 245), m.nozzleTemperaturesC)
        assertEquals(70, m.bedTemperatureC)
        assertEquals(13.0, m.filamentGrams!!, 0.0)
        assertEquals(55, m.layerCount)
    }

    @Test fun `invalid values stay unknown rather than losing materials or summing a partial list`() {
        val m = read("job.gcode", """
            ; nozzle_diameter = NaN
            ; filament_type = PLA; N/A
            ; total layers = -2
            ; filament used [g] = 1, broken
            ; temperature = 200,nope
        """.trimIndent().toByteArray()).metadata
        assertEquals(io.github.hermesgadget.zhop.core.model.PrintMetadata(), m)
    }

    @Test fun `read stops at the prefix and discards a cut off comment`() {
        val tail = "; nozzle_diameter = 0.4".toByteArray()
        val fixture = ByteArray(DocumentMetadata.MAX_GCODE_BYTES) { '\n'.code.toByte() }
        tail.copyInto(fixture, fixture.size - tail.size)
        val input = object : InputStream() {
            var consumed = 0
            override fun read(): Int {
                check(consumed < fixture.size) { "Read beyond metadata limit" }
                return fixture[consumed++].toInt() and 255
            }
        }
        val result = DocumentMetadata.read("job.gcode", input)
        assertNull(result.metadata.nozzleDiameterMm)
        assertEquals(DocumentMetadata.Issue.LIMIT_REACHED, result.issue)
    }

    @Test fun `3MF combines plate one XML with fallback G-code without using other plates`() {
        val result = read("job.gcode.3mf", zip(
            "Metadata/plate_2.gcode" to "; filament_type = ABS",
            "Metadata/slice_info.config" to """<config>
                <plate><metadata key="index" value="2"/><filament type="ABS" used_g="40"/></plate>
                <plate><metadata key="index" value="1"/><metadata key="nozzle_diameters" value="0.6"/>
                <filament type="PLA" used_g="4.2"/><filament type="PETG" used_g="2.8"/></plate></config>""",
            "Metadata/plate_1.gcode" to "; filament_type = ASA\n; nozzle_diameter = 0.4\n; bed_temperature = 65",
        ))
        assertEquals(setOf("PLA", "PETG"), result.metadata.materials)
        assertEquals(0.6, result.metadata.nozzleDiameterMm!!, 0.0)
        assertEquals(7.0, result.metadata.filamentGrams!!, 1e-6)
        assertEquals(65, result.metadata.bedTemperatureC)
    }

    @Test fun `a corrupt archive or non-sliced project is invalid`() {
        assertEquals(DocumentMetadata.Issue.INVALID_FILE, read("bad.3mf", "not a zip".toByteArray()).issue)
        assertEquals(DocumentMetadata.Issue.INVALID_FILE, read("project.3mf", zip("3D/3dmodel.model" to "mesh")).issue)
    }

    @Test fun `oversized archive entries end scanning without guessing file validity`() {
        val result = read("large.3mf", zip("3D/3dmodel.model" to "x".repeat(9 * 1024 * 1024)))
        assertEquals(DocumentMetadata.Issue.LIMIT_REACHED, result.issue)
    }

    @Test fun `an unsafe XML declaration is ignored in favor of G-code`() {
        val result = read("job.3mf", zip(
            "Metadata/slice_info.config" to """<!DOCTYPE config [<!ENTITY material 'ABS'>]>
                <config><plate><metadata key="index" value="1"/><filament type="&material;"/></plate></config>""",
            "Metadata/plate_1.gcode" to "; filament_type = PETG",
        ))
        assertEquals(setOf("PETG"), result.metadata.materials)
    }

    private fun read(name: String, bytes: ByteArray) = DocumentMetadata.read(name, bytes.inputStream())

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
