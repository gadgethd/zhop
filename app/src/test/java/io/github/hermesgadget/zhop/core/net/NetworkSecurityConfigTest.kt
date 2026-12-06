package io.github.hermesgadget.zhop.core.net

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class NetworkSecurityConfigTest {
    @Test fun manifestUsesSystemAndUserTrustWithExistingLanHttpSupport() {
        val main = File("src/main")
        val manifest = parse(File(main, "AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("@xml/network_security_config", application.getAttribute("android:networkSecurityConfig"))
        val config = parse(File(main, "res/xml/network_security_config.xml"))
        val base = config.getElementsByTagName("base-config").item(0) as Element
        assertEquals("true", base.getAttribute("cleartextTrafficPermitted"))
        val anchors = base.getElementsByTagName("certificates")
        assertEquals(setOf("system", "user"), (0 until anchors.length).map {
            (anchors.item(it) as Element).getAttribute("src")
        }.toSet())
    }

    private fun parse(file: File): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
}
