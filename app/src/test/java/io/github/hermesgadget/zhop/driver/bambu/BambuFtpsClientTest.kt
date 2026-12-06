package io.github.hermesgadget.zhop.driver.bambu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BambuFtpsClientTest {
    @Test
    fun parsesUnixFileListing() {
        val entry = BambuFtpsClient.parseListLine(
            "-rw-r--r--    1 bblp     bblp       259456 Dec  6 16:12 Untitled.gcode.3mf",
        )
        assertEquals("Untitled.gcode.3mf", entry?.name)
        assertEquals(259456L, entry?.size)
        assertFalse(entry?.isDirectory ?: true)
    }

    @Test
    fun parsesDirectoryListing() {
        val entry = BambuFtpsClient.parseListLine(
            "drwxr-xr-x    2 bblp     bblp         4096 Dec  6 16:12 model",
        )
        assertEquals("model", entry?.name)
        assertTrue(entry?.isDirectory ?: false)
    }

    @Test
    fun ignoresListingsThatAreNotUnixFormat() {
        assertEquals(null, BambuFtpsClient.parseListLine("229 Entering Extended Passive Mode"))
    }
}
