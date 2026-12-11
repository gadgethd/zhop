package io.github.hermesgadget.zhop.widget

import io.github.hermesgadget.zhop.core.model.PrinterState
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPresentationTest {
    @Test
    fun `a finished job reports the printer as idle`() {
        assertEquals(WidgetStatus.IDLE, PrinterState.FINISHED.toWidgetStatus())
        assertEquals(WidgetStatus.IDLE, PrinterState.IDLE.toWidgetStatus())
    }

    @Test
    fun `running states keep their own label`() {
        assertEquals(WidgetStatus.PRINTING, PrinterState.PRINTING.toWidgetStatus())
        assertEquals(WidgetStatus.PREPARING, PrinterState.PREPARING.toWidgetStatus())
        assertEquals(WidgetStatus.PAUSED, PrinterState.PAUSED.toWidgetStatus())
        assertEquals(WidgetStatus.FAILED, PrinterState.FAILED.toWidgetStatus())
    }
}
