package io.github.hermesgadget.zhop.ui.printer

import io.github.hermesgadget.zhop.core.model.PrintReadiness
import io.github.hermesgadget.zhop.core.model.PrintReadinessResult
import org.junit.Assert.*
import org.junit.Test

class PrintStartReviewTest {
    @Test fun `blocked review cannot dispatch even with acknowledgement`() {
        val blocked = PrintReadinessResult(PrintReadiness.BLOCKED)
        var starts = 0
        assertFalse(PrintStartApproval().submit(blocked, blocked, true) { starts++ })
        assertEquals(0, starts)
    }

    @Test fun `warnings and unknowns require acknowledgement and approval is single use`() {
        for (status in listOf(PrintReadiness.WARNING, PrintReadiness.UNKNOWN)) {
            val report = PrintReadinessResult(status)
            val approval = PrintStartApproval()
            var starts = 0
            assertFalse(approval.submit(report, report, false) { starts++ })
            assertTrue(approval.submit(report, report, true) { starts++ })
            assertFalse(approval.submit(report, report, true) { starts++ })
            assertEquals(1, starts)
        }
    }

    @Test fun `a fresh report must match the one the user saw`() {
        val shown = PrintReadinessResult(PrintReadiness.WARNING, reasons = listOf("Check filament"))
        val changed = shown.copy(reasons = listOf("Different filament"))
        assertFalse(PrintStartApproval().submit(shown, changed, true) { fail("Unexpected dispatch") })
    }

    @Test fun `ready requires no override`() {
        val ready = PrintReadinessResult(PrintReadiness.READY)
        assertTrue(PrintStartApproval().submit(ready, ready, false) {})
    }
}
