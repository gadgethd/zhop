package io.github.hermesgadget.zhop.core.gcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GcodePreviewTest {
    @Test
    fun keepsExtrudingMovesAndGroupsThemByLayer() {
        val gcode = """
            G90
            M82
            G1 Z0.2 F600
            G1 X0 Y0 F3000
            G1 X10 Y0 E0.5
            G1 X10 Y10 E1.0
            G1 Z0.4 F600
            G1 X0 Y10 E1.5
            G1 X0 Y0 E2.0
            G1 X5 Y5 F3000
        """.trimIndent()
        val preview = parseGcode(gcode)
        assertEquals(4, preview.segments.size)
        assertEquals(2, preview.layerCount)
        assertEquals(0, preview.segments[0].layer)
        assertEquals(1, preview.segments[2].layer)
        assertEquals(0f, preview.minX, 0.001f)
        assertEquals(10f, preview.maxX, 0.001f)
        assertFalse(preview.isEmpty)
    }

    @Test
    fun understandsRelativeExtrusionAndPositioning() {
        val gcode = """
            G91
            M83
            G1 Z0.2
            G1 X10 Y0 E0.2
            G1 X0 Y10 E0.2
        """.trimIndent()
        val preview = parseGcode(gcode)
        assertEquals(2, preview.segments.size)
        assertEquals(10f, preview.segments[0].x2, 0.001f)
        assertEquals(10f, preview.segments[1].y2, 0.001f)
    }

    @Test
    fun returnsAnEmptyPreviewForTravelOnlyFiles() {
        val preview = parseGcode("G90\nG1 X10 Y10\nG1 X20 Y20\n")
        assertTrue(preview.isEmpty)
        assertEquals(0, preview.layerCount)
    }

    @Test
    fun extractsTheFirstPlateFromA3mfArchive() {
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            zip.putNextEntry(ZipEntry("Metadata/plate_1.gcode"))
            zip.write("G90\nM83\nG1 Z0.2\nG1 X10 Y0 E0.2\n".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("Metadata/plate_2.gcode"))
            zip.write("G90\nG1 X99 Y99 E1\n".toByteArray())
            zip.closeEntry()
        }
        val text = extractGcodeFrom3mf(archive.toByteArray())
        assertTrue(text!!.contains("X10 Y0"))
        assertFalse(text.contains("X99 Y99"))
    }
}
