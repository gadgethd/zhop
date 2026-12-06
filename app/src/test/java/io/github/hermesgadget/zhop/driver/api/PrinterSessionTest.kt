package io.github.hermesgadget.zhop.driver.api

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.driver.moonraker.MoonrakerDriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PrinterSessionTest {
    @Test
    fun bindingKeepsTheProfileAndDriverCapabilitiesInOnePlace() {
        val profile = PrinterProfile(
            id = "printer-1",
            name = "Test printer",
            driver = DriverType.MOONRAKER,
            baseUrl = "http://printer.local:7125",
        )
        val session = MoonrakerDriver().bind(profile, null)
        assertSame(profile, session.profile)
        assertEquals(MoonrakerDriver().capabilities(profile), session.capabilities)
    }
}
