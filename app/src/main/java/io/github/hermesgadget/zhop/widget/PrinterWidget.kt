package io.github.hermesgadget.zhop.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.currentState
import androidx.glance.background
import androidx.glance.action.Action
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.coroutines.flow.flowOf

class PrinterWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val configure = actionStartActivity(
            Intent(context, PrinterWidgetConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
        )
        provideWidgetContent(context) { state ->
            val selectedId = currentState<Preferences>()[PRINTER_ID]
            val catalog = remember(context) {
                (context.applicationContext as? ZhopApplication)?.container?.repository?.profiles
                    ?: flowOf<List<PrinterProfile>?>(null)
            }
            val profiles by catalog.collectAsState(initial = null)
            when (val binding = state.binding(selectedId, profiles)) {
                is PrinterBinding.Bound -> SinglePrinterContent(binding.printer, state)
                PrinterBinding.Choose -> PrinterMessageCard("Choose a printer", "Tap to configure", "PRINTER", configure)
                PrinterBinding.Waiting -> PrinterMessageCard("Waiting for printer data", "Tap to configure", "PRINTER", configure)
                PrinterBinding.Unavailable -> PrinterMessageCard("Printer unavailable", "Tap to choose a printer", "PRINTER", configure)
            }
        }
    }

    companion object {
        val PRINTER_ID = stringPreferencesKey("printer_id")
    }
}

class PrinterWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PrinterWidget()
}

@Composable
internal fun SinglePrinterContent(
    printer: WidgetPrinter,
    state: WidgetPresentation,
    headerLabel: String = "PRINTER",
) {
    when (printer.displayStatus) {
        WidgetStatus.STALE, WidgetStatus.CONNECTING, WidgetStatus.UNKNOWN,
        WidgetStatus.AUTH_ERROR, WidgetStatus.PERMISSION_DENIED, WidgetStatus.FAILED -> {
            PrinterMessageCard(printer.displayStatus.label, printerStatusDetail(printer), printer.name)
            return
        }
        else -> Unit
    }
    val size = LocalSize.current
    if (size.height < 74.dp || (size.width < 148.dp && size.height < 110.dp)) {
        MicroPrinter(printer, headerLabel)
        return
    }
    if (printer.displayStatus == WidgetStatus.OFFLINE) {
        when {
            size.height < 100.dp -> CompactPrinter(printer, headerLabel)
            size.width >= 260.dp && size.height >= 170.dp -> OfflineWidePrinter(printer, headerLabel)
            size.height >= 300.dp && size.width < 260.dp -> TallOfflinePrinter(printer, headerLabel)
            size.height < 150.dp -> CompactPrinter(printer, headerLabel)
            else -> OfflinePrinter(printer, headerLabel)
        }
        return
    }
    if (printer.displayStatus == WidgetStatus.IDLE || printer.displayStatus == WidgetStatus.FINISHED) {
        when {
            size.height < 100.dp -> CompactPrinter(printer, headerLabel)
            size.width >= 260.dp && size.height >= 170.dp -> IdleWidePrinter(printer, headerLabel)
            else -> IdlePrinter(printer, headerLabel)
        }
        return
    }
    when {
        size.height < 100.dp -> CompactPrinter(printer, headerLabel)
        size.width >= 260.dp && size.height >= 170.dp -> WidePrinter(printer, headerLabel)
        size.height >= 300.dp && size.width < 240.dp -> TallPrinter(printer, headerLabel)
        size.height >= 300.dp -> LargePrinter(printer, state, headerLabel)
        size.height >= 180.dp -> PrinterCard(printer, headerLabel)
        size.height >= 130.dp -> MediumPrinter(printer, headerLabel)
        else -> CompactPrinter(printer, headerLabel)
    }
}

@Composable
private fun TallOfflinePrinter(printer: WidgetPrinter, headerLabel: String) {
    val width = LocalSize.current.width
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel, showLabel = width >= 160.dp)
            Spacer(GlanceModifier.height(8.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 2)
            Spacer(GlanceModifier.height(3.dp))
            Text("Waiting for printer", style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.defaultWeight())
            Column(GlanceModifier.fillMaxWidth()) {
                MetricPair(
                    leftLabel = "SEEN",
                    leftValue = printer.lastSeenAt?.let(::contactTime) ?: "—",
                    rightLabel = "RETRY",
                    rightValue = "On",
                )
                Spacer(GlanceModifier.height(10.dp))
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(widgetColors().surfaceRaised)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    Text("AUTO-RETRY", style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(4.dp))
                    Text("Check power and network.", style = metaStyle(), maxLines = 2)
                    Spacer(GlanceModifier.height(3.dp))
                    Text("Open Zhop to check the connection.", style = footerStyle(), maxLines = 2)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            FooterRow(
                left = "Open Zhop",
                updated = printer.lastSeenAt,
                showUpdated = width >= 200.dp,
            )
        }
    }
}

@Composable
private fun IdleWidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 154.dp
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
                Spacer(GlanceModifier.height(9.dp))
                Text(printer.name, style = if (compactLayout) titleStyle() else heroTitleStyle(), maxLines = 2)
                Spacer(GlanceModifier.height(3.dp))
                Text(jobLine(printer), style = metaStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = printer.lastSeenAt, showUpdated = !compactLayout)
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(GlanceModifier.width(detailWidth).fillMaxHeight()) {
                Text("READY", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Column(GlanceModifier.fillMaxWidth()) {
                    Row(modifier = GlanceModifier.fillMaxWidth()) {
                        MetricTile("NOZZLE", printer.nozzle?.let { "$it°" } ?: "—", GlanceModifier.defaultWeight())
                        Spacer(GlanceModifier.width(7.dp))
                        MetricTile("BED", printer.bed?.let { "$it°" } ?: "—", GlanceModifier.defaultWeight())
                    }
                    Spacer(GlanceModifier.height(7.dp))
                    MetricTile("LAYER", layerLabel(printer), GlanceModifier.fillMaxWidth())
                }
                Spacer(GlanceModifier.defaultWeight())
                Text("Open Zhop", style = footerStyle(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun OfflineWidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 154.dp
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
                Spacer(GlanceModifier.height(9.dp))
                Text(printer.name, style = if (compactLayout) titleStyle() else heroTitleStyle(), maxLines = 2)
                Spacer(GlanceModifier.height(3.dp))
                Text("Waiting for printer", style = metaStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = printer.lastSeenAt, showUpdated = !compactLayout)
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(
                modifier = GlanceModifier
                    .width(detailWidth)
                    .fillMaxHeight()
                    .background(widgetColors().surfaceRaised)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                Text("AUTO-RETRY", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(4.dp))
                Text("Check power and network.", style = metaStyle(), maxLines = 3)
                Spacer(GlanceModifier.defaultWeight())
                Text("Retry in Zhop", style = footerStyle(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun IdlePrinter(printer: WidgetPrinter, headerLabel: String) {
    val size = LocalSize.current
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 15.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(8.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(3.dp))
            Text(jobLine(printer), style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(11.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                MetricPair(
                    leftLabel = "NOZZLE",
                    leftValue = printer.nozzle?.let { "$it°" } ?: "—",
                    rightLabel = "BED",
                    rightValue = printer.bed?.let { "$it°" } ?: "—",
                )
                if (size.height >= 250.dp) {
                    Spacer(GlanceModifier.height(8.dp))
                    Column(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .background(widgetColors().surfaceRaised)
                            .cornerRadius(12.dp)
                            .padding(horizontal = 11.dp, vertical = 10.dp),
                    ) {
                        Text("NO ACTIVE JOB", style = sectionLabelStyle(), maxLines = 1)
                        Spacer(GlanceModifier.height(3.dp))
                        Text("Start a print from Zhop when you're ready.", style = metaStyle(), maxLines = 2)
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = printer.lastSeenAt)
            }
        }
    }
}

@Composable
private fun OfflinePrinter(printer: WidgetPrinter, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(9.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(5.dp))
            Text("Waiting for printer", style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(10.dp))
            Spacer(GlanceModifier.defaultWeight())
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(widgetColors().surfaceRaised)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text("AUTO-RETRY", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(4.dp))
                Text("Check the printer's power and network.", style = metaStyle(), maxLines = 2)
            }
            Spacer(GlanceModifier.height(7.dp))
            FooterRow(left = "Open Zhop", updated = printer.lastSeenAt)
        }
    }
}

@Composable
private fun PrinterHeader(printer: WidgetPrinter, headerLabel: String, showLabel: Boolean = true) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("ZHOP", style = brandStyle())
        if (showLabel) {
            Spacer(GlanceModifier.width(7.dp))
            Text(headerLabel, style = sectionLabelStyle(), maxLines = 1)
        }
        Spacer(GlanceModifier.defaultWeight())
        StatusPill(printer.displayStatus)
    }
}

@Composable
private fun MicroPrinter(printer: WidgetPrinter, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZHOP", style = brandStyle(), maxLines = 1)
                Spacer(GlanceModifier.width(6.dp))
                Text(headerLabel, style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                Text(printer.displayStatus.shortLabel, style = metaStyle(), maxLines = 1)
            }
            Spacer(GlanceModifier.height(2.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = titleStyle(),
                    maxLines = 1,
                )
                printer.progress?.let {
                    Text("$it%", style = progressStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CompactPrinter(printer: WidgetPrinter, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 11.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(5.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = titleStyle(),
                    maxLines = 1,
                )
                printer.progress?.let {
                    Text(
                        text = "$it%",
                        style = progressStyle(),
                        maxLines = 1,
                    )
                }
            }
            if (printer.displayStatus.isActive || printer.progress != null) {
                Spacer(GlanceModifier.height(4.dp))
                ProgressBar(printerProgress(printer), color = accentColor(printer))
            }
        }
    }
}

@Composable
private fun PrinterCard(printer: WidgetPrinter, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 15.dp, vertical = 12.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = heroTitleStyle(),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(8.dp))
                printer.progress?.let {
                    Text(
                        text = "$it%",
                        style = heroPercentStyle(),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Text(jobLine(printer), style = metaStyle(), maxLines = 1)
                if (printer.displayStatus.isActive || printer.progress != null) {
                    Spacer(GlanceModifier.height(7.dp))
                    ProgressBar(printerProgress(printer), color = accentColor(printer))
                }
                Spacer(GlanceModifier.height(10.dp))
                MetricPair(
                    leftLabel = "NOZZLE",
                    leftValue = printer.nozzle?.let { "$it°" } ?: "—",
                    rightLabel = "BED",
                    rightValue = printer.bed?.let { "$it°" } ?: "—",
                )
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = "Open Zhop",
                    updated = printer.lastSeenAt,
                )
            }
        }
    }
}

@Composable
private fun MediumPrinter(printer: WidgetPrinter, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(5.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = titleStyle(),
                    maxLines = 1,
                )
                printer.progress?.let {
                    Text(text = "$it%", style = heroPercentStyle(), maxLines = 1)
                }
            }
            Text(jobLine(printer), style = metaStyle(), maxLines = 1)
            if (printer.displayStatus.isActive || printer.progress != null) {
                Spacer(GlanceModifier.height(6.dp))
                ProgressBar(printerProgress(printer), color = accentColor(printer))
            }
        }
    }
}

@Composable
private fun TallPrinter(printer: WidgetPrinter, headerLabel: String) {
    val compactLayout = LocalSize.current.width < 240.dp
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
            Spacer(GlanceModifier.height(7.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Column(GlanceModifier.fillMaxWidth()) {
                    Text(printer.name, style = heroTitleStyle(), maxLines = 2)
                    Spacer(GlanceModifier.height(3.dp))
                    Text(jobLine(printer), style = metaStyle(), maxLines = 2)
                    if (printer.displayStatus.isActive || printer.progress != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        ProgressBar(printerProgress(printer), color = accentColor(printer))
                        printer.progress?.let {
                            Spacer(GlanceModifier.height(6.dp))
                            Text("$it%", style = heroPercentStyle(), maxLines = 1)
                        }
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Column(GlanceModifier.fillMaxWidth()) {
                    Text("TEMPERATURES", style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(5.dp))
                    MetricPair(
                        leftLabel = "NOZZLE",
                        leftValue = printer.nozzle?.let { "$it°" } ?: "—",
                        rightLabel = "BED",
                        rightValue = printer.bed?.let { "$it°" } ?: "—",
                    )
                }
                Spacer(GlanceModifier.defaultWeight())
                Column(GlanceModifier.fillMaxWidth()) {
                    Text("JOB", style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(5.dp))
                    MetricPair(
                        leftLabel = "LAYER",
                        leftValue = layerLabel(printer),
                        rightLabel = "LEFT",
                        rightValue = leftLabel(printer),
                    )
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = "Open Zhop",
                    updated = printer.lastSeenAt,
                    showUpdated = !compactLayout,
                )
            }
        }
    }
}

@Composable
private fun WidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 142.dp
    WidgetSurface {
        Row(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
                Spacer(GlanceModifier.height(9.dp))
                Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    Text(
                        printer.name,
                        style = if (compactLayout) titleStyle() else heroTitleStyle(),
                        maxLines = 1,
                    )
                    Text(jobLine(printer), style = metaStyle(), maxLines = if (compactLayout) 2 else 1)
                    if (printer.displayStatus.isActive || printer.progress != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        ProgressBar(printerProgress(printer), color = accentColor(printer))
                    }
                    if (!compactLayout) {
                        Spacer(GlanceModifier.height(11.dp))
                        MetricPair(
                            leftLabel = "NOZZLE",
                            leftValue = printer.nozzle?.let { "$it°" } ?: "—",
                            rightLabel = "BED",
                            rightValue = printer.bed?.let { "$it°" } ?: "—",
                        )
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    FooterRow(
                        left = "Open Zhop",
                        updated = printer.lastSeenAt,
                        showUpdated = !compactLayout,
                    )
                }
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(modifier = GlanceModifier.width(detailWidth).fillMaxHeight()) {
                Text("JOB", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Column(GlanceModifier.fillMaxWidth()) {
                    if (compactLayout) {
                        MetricTile("NOZZLE", printer.nozzle?.let { "$it°" } ?: "—", GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile("BED", printer.bed?.let { "$it°" } ?: "—", GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile("LAYER", layerLabel(printer), GlanceModifier.fillMaxWidth())
                    } else {
                        MetricTile("LAYER", layerLabel(printer), GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile("LEFT", leftLabel(printer), GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile("ELAPSED", elapsedLabel(printer), GlanceModifier.fillMaxWidth())
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                if (!compactLayout) {
                    Text(
                        text = jobLine(printer),
                        style = footerStyle(),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun LargePrinter(printer: WidgetPrinter, state: WidgetPresentation, headerLabel: String) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(10.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = heroTitleStyle(),
                    maxLines = 1,
                )
                printer.progress?.let {
                    Text(
                        text = "$it%",
                        style = heroPercentStyle(),
                        maxLines = 1,
                    )
                }
            }
            if (printer.displayStatus.isActive || printer.progress != null) {
                Spacer(GlanceModifier.height(10.dp))
                ProgressBar(printerProgress(printer), color = accentColor(printer))
            }
            Spacer(GlanceModifier.height(16.dp))
            Column(GlanceModifier.fillMaxWidth()) {
                Text("TEMPERATURES", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    MetricTile("NOZZLE", printer.nozzle?.let { "$it°" } ?: "—", GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile("BED", printer.bed?.let { "$it°" } ?: "—", GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile("LAYER", layerLabel(printer), GlanceModifier.defaultWeight())
                }
            }
            Spacer(GlanceModifier.height(16.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Text("JOB", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    MetricTile("ELAPSED", elapsedLabel(printer), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile("REMAINING", leftLabel(printer), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile("FILAMENT", filamentLabel(printer), GlanceModifier.defaultWeight())
                }
                Spacer(GlanceModifier.height(12.dp))
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("FLEET", style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.defaultWeight())
                    Text("${state.printers.size} printers", style = metaStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = printer.lastSeenAt)
            }
        }
    }
}

@Composable
private fun PrinterMessageCard(title: String, detail: String, header: String, action: Action? = null) {
    val compact = LocalSize.current.height < 100.dp
    WidgetSurface(action) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(header, style = metaStyle(), maxLines = 1)
            Text(title, style = titleStyle(), maxLines = if (compact) 1 else 2)
            Text(detail, style = footerStyle(), maxLines = if (compact) 1 else 2)
        }
    }
}

private fun printerStatusDetail(printer: WidgetPrinter): String =
    if (printer.displayStatus == WidgetStatus.STALE) {
        val status = printer.printerState.toWidgetStatus().label
        printer.lastSeenAt?.takeIf { it > 0 }?.let { "Last known: $status · ${contactTime(it)}" }
            ?: "Last known: $status · Time unknown"
    } else {
        when (printer.displayStatus) {
            WidgetStatus.PERMISSION_DENIED -> "Open Zhop to grant access"
            WidgetStatus.CONNECTING -> "Waiting for printer data"
            WidgetStatus.FAILED -> printer.fileName ?: "Open Zhop for details"
            else -> "Open Zhop for details"
        }
    }

private fun jobLine(printer: WidgetPrinter): String = when (printer.displayStatus) {
    WidgetStatus.PRINTING, WidgetStatus.PREPARING, WidgetStatus.PAUSED ->
        printer.fileName?.takeIf { it.isNotBlank() } ?: printer.displayStatus.label
    WidgetStatus.IDLE -> "Ready to print"
    WidgetStatus.OFFLINE -> "Waiting for printer"
    else -> printer.displayStatus.label
}

private fun leftLabel(printer: WidgetPrinter): String =
    printer.remainingSeconds?.let(::durationShort) ?: "—"

private fun elapsedLabel(printer: WidgetPrinter): String =
    printer.elapsedSeconds?.let(::durationShort) ?: "—"

private fun filamentLabel(printer: WidgetPrinter): String =
    printer.filamentGrams?.let { "${it.toInt()} g" } ?: "—"

private fun layerLabel(printer: WidgetPrinter): String =
    printer.layer?.let { layer ->
        printer.totalLayers?.let { "$layer/$it" } ?: layer.toString()
    } ?: "—"

@Composable
private fun accentColor(printer: WidgetPrinter): ColorProvider =
    printer.accentArgb?.let { ColorProvider(Color(it.toInt())) } ?: widgetColors().accent
