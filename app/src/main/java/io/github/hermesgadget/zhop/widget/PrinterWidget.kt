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
import androidx.glance.LocalContext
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
import io.github.hermesgadget.zhop.R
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
                is PrinterBinding.Bound -> SinglePrinterContent(
                    binding.printer,
                    state,
                    headerLabel = context.getString(R.string.widget_label_printer),
                )
                PrinterBinding.Choose -> PrinterMessageCard(
                    context.getString(R.string.widget_choose_a_printer),
                    context.getString(R.string.widget_tap_to_configure),
                    context.getString(R.string.widget_label_printer),
                    configure,
                )
                PrinterBinding.Waiting -> PrinterMessageCard(
                    context.getString(R.string.widget_waiting_for_printer_data),
                    context.getString(R.string.widget_tap_to_configure),
                    context.getString(R.string.widget_label_printer),
                    configure,
                )
                PrinterBinding.Unavailable -> PrinterMessageCard(
                    context.getString(R.string.widget_printer_unavailable),
                    context.getString(R.string.widget_tap_to_choose_printer),
                    context.getString(R.string.widget_label_printer),
                    configure,
                )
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
    headerLabel: String,
) {
    val context = LocalContext.current
    when (printer.displayStatus) {
        WidgetStatus.STALE, WidgetStatus.CONNECTING, WidgetStatus.UNKNOWN,
        WidgetStatus.AUTH_ERROR, WidgetStatus.PERMISSION_DENIED, WidgetStatus.FAILED -> {
            PrinterMessageCard(printer.displayStatus.label, printerStatusDetail(context, printer), printer.name)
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
    val context = LocalContext.current
    val width = LocalSize.current.width
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel, showLabel = width >= 160.dp)
            Spacer(GlanceModifier.height(8.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 2)
            Spacer(GlanceModifier.height(3.dp))
            Text(context.getString(R.string.widget_waiting_for_printer), style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.defaultWeight())
            Column(GlanceModifier.fillMaxWidth()) {
                MetricPair(
                    leftLabel = context.getString(R.string.widget_seen),
                    leftValue = printer.lastSeenAt?.let(::contactTime) ?: "—",
                    rightLabel = context.getString(R.string.widget_retry),
                    rightValue = context.getString(R.string.common_on),
                )
                Spacer(GlanceModifier.height(10.dp))
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(widgetColors().surfaceRaised)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    Text(context.getString(R.string.widget_auto_retry), style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(4.dp))
                    Text(context.getString(R.string.widget_check_power_and_network), style = metaStyle(), maxLines = 2)
                    Spacer(GlanceModifier.height(3.dp))
                    Text(context.getString(R.string.widget_open_zhop_check_connection), style = footerStyle(), maxLines = 2)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            FooterRow(
                left = context.getString(R.string.widget_open_zhop),
                updated = printer.lastSeenAt,
                showUpdated = width >= 200.dp,
            )
        }
    }
}

@Composable
private fun IdleWidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 154.dp
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
                Spacer(GlanceModifier.height(9.dp))
                Text(printer.name, style = if (compactLayout) titleStyle() else heroTitleStyle(), maxLines = 2)
                Spacer(GlanceModifier.height(3.dp))
                Text(jobLine(context, printer), style = metaStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = context.getString(R.string.widget_open_zhop), updated = printer.lastSeenAt, showUpdated = !compactLayout)
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(GlanceModifier.width(detailWidth).fillMaxHeight()) {
                Text(context.getString(R.string.widget_ready), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Column(GlanceModifier.fillMaxWidth()) {
                    Row(modifier = GlanceModifier.fillMaxWidth()) {
                        MetricTile(context.getString(R.string.widget_nozzle), printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.defaultWeight())
                        Spacer(GlanceModifier.width(7.dp))
                        MetricTile(context.getString(R.string.widget_bed), printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.defaultWeight())
                    }
                    Spacer(GlanceModifier.height(7.dp))
                    MetricTile(context.getString(R.string.widget_layer), layerLabel(context, printer), GlanceModifier.fillMaxWidth())
                }
                Spacer(GlanceModifier.defaultWeight())
                Text(context.getString(R.string.widget_open_zhop), style = footerStyle(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun OfflineWidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 154.dp
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
                Spacer(GlanceModifier.height(9.dp))
                Text(printer.name, style = if (compactLayout) titleStyle() else heroTitleStyle(), maxLines = 2)
                Spacer(GlanceModifier.height(3.dp))
                Text(context.getString(R.string.widget_waiting_for_printer), style = metaStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = context.getString(R.string.widget_open_zhop), updated = printer.lastSeenAt, showUpdated = !compactLayout)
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
                Text(context.getString(R.string.widget_auto_retry), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(4.dp))
                Text(context.getString(R.string.widget_check_power_and_network), style = metaStyle(), maxLines = 3)
                Spacer(GlanceModifier.defaultWeight())
                Text(context.getString(R.string.widget_retry_in_zhop), style = footerStyle(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun IdlePrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
    val size = LocalSize.current
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 15.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(8.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(3.dp))
            Text(jobLine(context, printer), style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(11.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                MetricPair(
                    leftLabel = context.getString(R.string.widget_nozzle),
                    leftValue = printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                    rightLabel = context.getString(R.string.widget_bed),
                    rightValue = printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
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
                        Text(context.getString(R.string.widget_no_active_job), style = sectionLabelStyle(), maxLines = 1)
                        Spacer(GlanceModifier.height(3.dp))
                        Text(context.getString(R.string.widget_start_print_when_ready), style = metaStyle(), maxLines = 2)
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = context.getString(R.string.widget_open_zhop), updated = printer.lastSeenAt)
            }
        }
    }
}

@Composable
private fun OfflinePrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel)
            Spacer(GlanceModifier.height(9.dp))
            Text(printer.name, style = heroTitleStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(5.dp))
            Text(context.getString(R.string.widget_waiting_for_printer), style = metaStyle(), maxLines = 1)
            Spacer(GlanceModifier.height(10.dp))
            Spacer(GlanceModifier.defaultWeight())
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(widgetColors().surfaceRaised)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text(context.getString(R.string.widget_auto_retry), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(4.dp))
                Text(context.getString(R.string.widget_check_printer_power_network), style = metaStyle(), maxLines = 2)
            }
            Spacer(GlanceModifier.height(7.dp))
            FooterRow(left = context.getString(R.string.widget_open_zhop), updated = printer.lastSeenAt)
        }
    }
}

@Composable
private fun PrinterHeader(printer: WidgetPrinter, headerLabel: String, showLabel: Boolean = true) {
    val context = LocalContext.current
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(context.getString(R.string.widget_brand), style = brandStyle())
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
    val context = LocalContext.current
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(context.getString(R.string.widget_brand), style = brandStyle(), maxLines = 1)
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
                    Text(context.getString(R.string.widget_percent, it), style = progressStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CompactPrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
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
                        text = context.getString(R.string.widget_percent, it),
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
    val context = LocalContext.current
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
                        text = context.getString(R.string.widget_percent, it),
                        style = heroPercentStyle(),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Text(jobLine(context, printer), style = metaStyle(), maxLines = 1)
                if (printer.displayStatus.isActive || printer.progress != null) {
                    Spacer(GlanceModifier.height(7.dp))
                    ProgressBar(printerProgress(printer), color = accentColor(printer))
                }
                Spacer(GlanceModifier.height(10.dp))
                MetricPair(
                    leftLabel = context.getString(R.string.widget_nozzle),
                    leftValue = printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                    rightLabel = context.getString(R.string.widget_bed),
                    rightValue = printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                )
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = context.getString(R.string.widget_open_zhop),
                    updated = printer.lastSeenAt,
                )
            }
        }
    }
}

@Composable
private fun MediumPrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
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
                    Text(text = context.getString(R.string.widget_percent, it), style = heroPercentStyle(), maxLines = 1)
                }
            }
            Text(jobLine(context, printer), style = metaStyle(), maxLines = 1)
            if (printer.displayStatus.isActive || printer.progress != null) {
                Spacer(GlanceModifier.height(6.dp))
                ProgressBar(printerProgress(printer), color = accentColor(printer))
            }
        }
    }
}

@Composable
private fun TallPrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
    val compactLayout = LocalSize.current.width < 240.dp
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            PrinterHeader(printer, headerLabel, showLabel = !compactLayout)
            Spacer(GlanceModifier.height(7.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Column(GlanceModifier.fillMaxWidth()) {
                    Text(printer.name, style = heroTitleStyle(), maxLines = 2)
                    Spacer(GlanceModifier.height(3.dp))
                    Text(jobLine(context, printer), style = metaStyle(), maxLines = 2)
                    if (printer.displayStatus.isActive || printer.progress != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        ProgressBar(printerProgress(printer), color = accentColor(printer))
                        printer.progress?.let {
                            Spacer(GlanceModifier.height(6.dp))
                            Text(context.getString(R.string.widget_percent, it), style = heroPercentStyle(), maxLines = 1)
                        }
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Column(GlanceModifier.fillMaxWidth()) {
                    Text(context.getString(R.string.widget_temperatures), style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(5.dp))
                    MetricPair(
                        leftLabel = context.getString(R.string.widget_nozzle),
                        leftValue = printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                        rightLabel = context.getString(R.string.widget_bed),
                        rightValue = printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                    )
                }
                Spacer(GlanceModifier.defaultWeight())
                Column(GlanceModifier.fillMaxWidth()) {
                    Text(context.getString(R.string.widget_job), style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(5.dp))
                    MetricPair(
                        leftLabel = context.getString(R.string.widget_layer),
                        leftValue = layerLabel(context, printer),
                        rightLabel = context.getString(R.string.widget_left),
                        rightValue = leftLabel(context, printer),
                    )
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = context.getString(R.string.widget_open_zhop),
                    updated = printer.lastSeenAt,
                    showUpdated = !compactLayout,
                )
            }
        }
    }
}

@Composable
private fun WidePrinter(printer: WidgetPrinter, headerLabel: String) {
    val context = LocalContext.current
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
                    Text(jobLine(context, printer), style = metaStyle(), maxLines = if (compactLayout) 2 else 1)
                    if (printer.displayStatus.isActive || printer.progress != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        ProgressBar(printerProgress(printer), color = accentColor(printer))
                    }
                    if (!compactLayout) {
                        Spacer(GlanceModifier.height(11.dp))
                        MetricPair(
                            leftLabel = context.getString(R.string.widget_nozzle),
                            leftValue = printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                            rightLabel = context.getString(R.string.widget_bed),
                            rightValue = printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—",
                        )
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    FooterRow(
                        left = context.getString(R.string.widget_open_zhop),
                        updated = printer.lastSeenAt,
                        showUpdated = !compactLayout,
                    )
                }
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(modifier = GlanceModifier.width(detailWidth).fillMaxHeight()) {
                Text(context.getString(R.string.widget_job), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Column(GlanceModifier.fillMaxWidth()) {
                    if (compactLayout) {
                        MetricTile(context.getString(R.string.widget_nozzle), printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile(context.getString(R.string.widget_bed), printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile(context.getString(R.string.widget_layer), layerLabel(context, printer), GlanceModifier.fillMaxWidth())
                    } else {
                        MetricTile(context.getString(R.string.widget_layer), layerLabel(context, printer), GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile(context.getString(R.string.widget_left), leftLabel(context, printer), GlanceModifier.fillMaxWidth())
                        Spacer(GlanceModifier.height(7.dp))
                        MetricTile(context.getString(R.string.widget_elapsed), elapsedLabel(context, printer), GlanceModifier.fillMaxWidth())
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                if (!compactLayout) {
                    Text(
                        text = jobLine(context, printer),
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
    val context = LocalContext.current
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
                        text = context.getString(R.string.widget_percent, it),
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
                Text(context.getString(R.string.widget_temperatures), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    MetricTile(context.getString(R.string.widget_nozzle), printer.nozzle?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile(context.getString(R.string.widget_bed), printer.bed?.let { context.getString(R.string.widget_temperature, it) } ?: "—", GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile(context.getString(R.string.widget_layer), layerLabel(context, printer), GlanceModifier.defaultWeight())
                }
            }
            Spacer(GlanceModifier.height(16.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Text(context.getString(R.string.widget_job), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    MetricTile(context.getString(R.string.widget_elapsed), elapsedLabel(context, printer), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile(context.getString(R.string.widget_remaining), leftLabel(context, printer), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    MetricTile(context.getString(R.string.widget_filament), filamentLabel(context, printer), GlanceModifier.defaultWeight())
                }
                Spacer(GlanceModifier.height(12.dp))
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(context.getString(R.string.widget_label_fleet), style = sectionLabelStyle(), maxLines = 1)
                    Spacer(GlanceModifier.defaultWeight())
                    Text(context.resources.getQuantityString(R.plurals.widget_printer_count_many, state.printers.size, state.printers.size), style = metaStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = context.getString(R.string.widget_open_zhop), updated = printer.lastSeenAt)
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

private fun printerStatusDetail(context: Context, printer: WidgetPrinter): String =
    if (printer.displayStatus == WidgetStatus.STALE) {
        val status = printer.printerState.toWidgetStatus().label
        printer.lastSeenAt?.takeIf { it > 0 }?.let {
            context.getString(R.string.widget_last_known_at, status, contactTime(it))
        } ?: context.getString(R.string.widget_last_known_time_unknown, status)
    } else {
        when (printer.displayStatus) {
            WidgetStatus.PERMISSION_DENIED -> context.getString(R.string.widget_open_zhop_grant_access)
            WidgetStatus.CONNECTING -> context.getString(R.string.widget_waiting_for_printer_data)
            WidgetStatus.FAILED -> printer.fileName ?: context.getString(R.string.widget_open_zhop_for_details)
            else -> context.getString(R.string.widget_open_zhop_for_details)
        }
    }

private fun jobLine(context: Context, printer: WidgetPrinter): String = when (printer.displayStatus) {
    WidgetStatus.PRINTING, WidgetStatus.PREPARING, WidgetStatus.PAUSED ->
        printer.fileName?.takeIf { it.isNotBlank() } ?: printer.displayStatus.label
    WidgetStatus.IDLE -> context.getString(R.string.widget_ready_to_print)
    WidgetStatus.OFFLINE -> context.getString(R.string.widget_waiting_for_printer)
    else -> printer.displayStatus.label
}

private fun leftLabel(context: Context, printer: WidgetPrinter): String =
    printer.remainingSeconds?.let { durationShort(context, it) } ?: "—"

private fun elapsedLabel(context: Context, printer: WidgetPrinter): String =
    printer.elapsedSeconds?.let { durationShort(context, it) } ?: "—"

private fun filamentLabel(context: Context, printer: WidgetPrinter): String =
    printer.filamentGrams?.let { context.getString(R.string.widget_filament_grams, it.toInt()) } ?: "—"

private fun layerLabel(context: Context, printer: WidgetPrinter): String =
    printer.layer?.let { layer ->
        printer.totalLayers?.let { context.getString(R.string.widget_layer_of_total, layer, it) }
            ?: layer.toString()
    } ?: "—"

@Composable
private fun accentColor(printer: WidgetPrinter): ColorProvider =
    printer.accentArgb?.let { ColorProvider(Color(it.toInt())) } ?: widgetColors().accent
