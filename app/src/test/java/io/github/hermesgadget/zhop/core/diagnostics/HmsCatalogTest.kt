package io.github.hermesgadget.zhop.core.diagnostics

import io.github.hermesgadget.zhop.core.model.PrinterMessage
import org.junit.Assert.*
import org.junit.Test

class HmsCatalogTest {
    @Test fun `bundled code resolves offline while keeping original spelling`() {
        val catalog = HmsCatalog.fromJson(java.io.File("src/main/res/raw/hms_catalog.json").readText())
        val raw = "0700-2000-0002-0001"
        val explanation = catalog.explain(PrinterMessage("HMS $raw", "Module 7"))!!
        assertEquals(raw, explanation.rawCode)
        assertEquals("Module 7", explanation.module)
        assertTrue(explanation.entry!!.suggestedAction.contains("spool", ignoreCase = true))
        assertEquals(explanation.entry, catalog.lookup("HMS_0700_2000_0002_0001"))
    }

    @Test fun `unknown code has no guessed explanation and raw module stays intact`() {
        val explanation = HmsCatalog.EMPTY.explain(PrinterMessage("HMS 00aa-bbcc", "Module 97"))!!
        assertEquals("00aa-bbcc", explanation.rawCode)
        assertEquals("Module 97", explanation.module)
        assertNull(explanation.entry)
    }

    @Test fun `a duplicated normalized code is rejected rather than picking a cause`() {
        val entry = """{"title":"T","likelyCause":"C","suggestedAction":"A"}"""
        assertThrows(IllegalArgumentException::class.java) {
            HmsCatalog.fromJson("""{"07008011":$entry,"0700-8011":$entry}""")
        }
    }

    @Test fun `a duplicate literal JSON key is rejected too`() {
        val entry = """{"title":"T","likelyCause":"C","suggestedAction":"A"}"""
        assertThrows(IllegalArgumentException::class.java) {
            HmsCatalog.fromJson("""{"07008011":$entry,"07008011":$entry}""")
        }
    }

    @Test fun `missing catalog severity stays null`() {
        val catalog = HmsCatalog.fromJson("""{"07008011":{"title":"T","likelyCause":"C","suggestedAction":"A"}}""")
        assertNull(catalog.lookup("0700 8011")!!.severity)
    }

    @Test fun `a Klipper error stays separate from HMS and has next steps`() {
        val message = PrinterMessage("Klipper shutdown", "MCU timer too close", PrinterMessage.Severity.ERROR)
        assertNull(HmsCatalog.EMPTY.explain(message))
        assertNotNull(moonrakerErrorAdvice(message))
        assertNull(moonrakerErrorAdvice(PrinterMessage("Printer message", "Layer 12")))
    }
}
