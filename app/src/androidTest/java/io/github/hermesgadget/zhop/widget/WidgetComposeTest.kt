package io.github.hermesgadget.zhop.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrinterState
import org.junit.Test

class WidgetComposeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun printer(
        name: String = "Workshop A1 mini",
        state: PrinterState = PrinterState.PRINTING,
        progress: Int? = 50,
    ) = WidgetPrinter(
        id = "p1",
        name = name,
        state = state.name,
        connection = ConnectionStatus.ONLINE.name,
        progress = progress,
        fileName = "Vase mode demo",
        nozzle = 220,
        bed = 60,
        remainingSeconds = 3_600,
        layer = 88,
        totalLayers = 200,
        lastSeenAt = System.currentTimeMillis(),
        displayStatus = WidgetStatus.PRINTING,
    )

    private fun presentation(vararg printers: WidgetPrinter) =
        WidgetPresentation(printers.toList())

    @Test
    fun fleetTinyShowsActivePrinter() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 70.dp))
        provideComposable { WidgetBody(presentation(printer())) }
        onNode(hasText("Workshop A1 mini")).assertExists()
    }

    @Test
    fun fleetMediumShowsJobAndProgress() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 130.dp))
        provideComposable { WidgetBody(presentation(printer())) }
        onNode(hasText("Workshop A1 mini")).assertExists()
        onNode(hasText("50%")).assertExists()
    }

    @Test
    fun fleetBoardShowsAllPrinters() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(300.dp, 320.dp))
        provideComposable {
            WidgetBody(
                presentation(
                    printer(),
                    printer(name = "Voron", state = PrinterState.IDLE, progress = null)
                        .copy(displayStatus = WidgetStatus.IDLE),
                ),
            )
        }
        onNode(hasText("Voron")).assertExists()
    }

    @Test
    fun emptyFleetShowsAddPrinter() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 130.dp))
        provideComposable { WidgetBody(presentation()) }
        onNode(hasText("Add a printer")).assertExists()
    }

    @Test
    fun singlePrinterWidgetShowsNameAndState() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 110.dp))
        provideComposable {
            SinglePrinterContent(
                printer = printer(),
                state = presentation(printer()),
                headerLabel = "Printer",
            )
        }
        onNode(hasText("Workshop A1 mini")).assertExists()
        onNode(hasText("PRINTING")).assertExists()
    }

    @Test
    fun activePrintWidgetShowsActiveJob() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 150.dp))
        provideComposable {
            SinglePrinterContent(
                printer = printer(),
                state = presentation(printer()),
                headerLabel = "Active",
            )
        }
        onNode(hasText("Vase mode demo")).assertExists()
        onNode(hasText("50%")).assertExists()
    }
}
