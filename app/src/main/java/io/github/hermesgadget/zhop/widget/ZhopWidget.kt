package io.github.hermesgadget.zhop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.hermesgadget.zhop.MainActivity
import java.text.DateFormat
import java.util.Date

class ZhopWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideWidgetContent(context) { WidgetBody(it) }
    }
}

class ZhopWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZhopWidget()
}

@Composable
private fun WidgetBody(state: WidgetPresentation) {
    val size = LocalSize.current
    val active = state.activePrinters.firstOrNull()
    when {
        size.height < 74.dp || (size.width < 148.dp && size.height < 110.dp) -> FleetTiny(state, active)
        size.height < 100.dp -> FleetCompact(state, active)
        size.width >= 260.dp && size.height >= 300.dp -> FleetBoard(state, active)
        size.height >= 380.dp -> FleetBoard(state, active)
        size.width >= 260.dp && size.height >= 190.dp -> FleetWide(state, active)
        size.height >= 200.dp -> FleetCard(state, active)
        size.height >= 130.dp -> FleetMedium(state, active)
        else -> FleetCompact(state, active)
    }
}

@Composable
private fun FleetTiny(state: WidgetPresentation, active: WidgetPrinter?) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZHOP", style = brandStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                if (active != null) {
                    Text(active.displayStatus.shortLabel, style = metaStyle(), maxLines = 1)
                } else {
                    Text(printerCountLabel(state.printers.size), style = metaStyle(), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = active?.name ?: state.headline,
                    modifier = GlanceModifier.defaultWeight(),
                    style = titleStyle(),
                    maxLines = 1,
                )
                active?.progress?.let {
                    Text("$it%", style = progressStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FleetCompact(state: WidgetPresentation, active: WidgetPrinter?) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZHOP", style = brandStyle())
                Spacer(GlanceModifier.defaultWeight())
                if (active != null) {
                    StatusPill(active.displayStatus)
                } else {
                    Text(printerCountLabel(state.printers.size), style = metaStyle(), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            if (active != null) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = active.name,
                        modifier = GlanceModifier.defaultWeight(),
                        style = titleStyle(),
                        maxLines = 1,
                    )
                    Text(
                        text = active.progress?.let { "$it%" } ?: active.displayStatus.label,
                        style = progressStyle(),
                    )
                }
                Spacer(GlanceModifier.height(5.dp))
                ProgressBar(printerProgress(active), color = widgetColors().accent)
            } else {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = state.headline,
                        modifier = GlanceModifier.defaultWeight(),
                        style = titleStyle(),
                        maxLines = 1,
                    )
                    Text(printerCountLabel(state.printers.size), style = metaStyle(), maxLines = 1)
                }
                if (state.printers.isNotEmpty()) {
                    Spacer(GlanceModifier.height(3.dp))
                    Text(state.summary, style = metaStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FleetMedium(state: WidgetPresentation, active: WidgetPrinter?) {
    WidgetSurface {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(GlanceModifier.defaultWeight()) {
                FleetHeader(state)
                Spacer(GlanceModifier.height(7.dp))
                if (active != null) {
                    Text(active.name, style = titleStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(5.dp))
                    ProgressBar(printerProgress(active), color = widgetColors().accent)
                } else {
                    Text(state.headline, style = titleStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(3.dp))
                    Text(state.summary, style = metaStyle(), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.width(14.dp))
            if (active != null) {
                active.progress?.let {
                    Text(
                        text = "$it%",
                        style = heroPercentStyle(),
                    )
                }
            } else if (state.printers.isNotEmpty()) {
                state.printers.singleOrNull()?.let { StatusPill(it.displayStatus) }
            }
        }
    }
}

@Composable
private fun FleetCard(state: WidgetPresentation, active: WidgetPrinter?) {
    val size = LocalSize.current
    val maxRows = if (size.height >= 260.dp) 4 else 3
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 15.dp)) {
            FleetHeader(state, trailing = printerCountLabel(state.printers.size).takeIf { state.printers.isNotEmpty() })
            Spacer(GlanceModifier.height(10.dp))
            if (active != null) {
                ActiveHero(active, showMetrics = true)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = state.printers.singleOrNull()?.lastSeenAt)
            } else {
                Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.headline,
                            modifier = GlanceModifier.defaultWeight(),
                            style = heroTitleStyle(),
                            maxLines = 1,
                        )
                    }
                    if (state.printers.isNotEmpty()) {
                        Text(state.summary, style = metaStyle(), maxLines = 1)
                        Spacer(GlanceModifier.height(10.dp))
                        Column(GlanceModifier.fillMaxWidth()) {
                            state.printers.take(maxRows).forEach { printer ->
                                PrinterMiniTile(printer, GlanceModifier.fillMaxWidth())
                                Spacer(GlanceModifier.height(6.dp))
                            }
                        }
                        if (size.height >= 260.dp && state.printers.any { it.displayStatus == WidgetStatus.IDLE }) {
                            Column(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(widgetColors().surfaceRaised)
                                    .cornerRadius(12.dp)
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                            ) {
                                Text("READY TO PRINT", style = sectionLabelStyle(), maxLines = 1)
                                Spacer(GlanceModifier.height(3.dp))
                                Text("Open Zhop to start a job.", style = metaStyle(), maxLines = 1)
                            }
                        } else if (size.height >= 260.dp) {
                            Column(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(widgetColors().surfaceRaised)
                                    .cornerRadius(12.dp)
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                            ) {
                                Text("CHECK STATUS", style = sectionLabelStyle(), maxLines = 1)
                                Spacer(GlanceModifier.height(3.dp))
                                Text("Open Zhop for details.", style = metaStyle(), maxLines = 1)
                            }
                        }
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    FooterRow(left = "Open Zhop", updated = state.printers.singleOrNull()?.lastSeenAt)
                }
            }
        }
    }
}

@Composable
private fun FleetWide(state: WidgetPresentation, active: WidgetPrinter?) {
    val compactLayout = LocalSize.current.width < 320.dp
    val detailWidth = if (compactLayout) 120.dp else 154.dp
    WidgetSurface {
        Row(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                FleetHeader(state, trailing = if (compactLayout) "" else null)
                Spacer(GlanceModifier.height(10.dp))
                if (active != null) {
                    ActiveHero(active, showMetrics = !compactLayout)
                } else {
                    Text(
                        text = state.headline,
                        style = if (compactLayout) titleStyle() else heroTitleStyle(),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(3.dp))
                    Text(state.summary, style = metaStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = "Open Zhop",
                    updated = state.printers.singleOrNull()?.lastSeenAt,
                    showUpdated = !compactLayout,
                )
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(modifier = GlanceModifier.width(detailWidth).fillMaxHeight()) {
                Text("FLEET", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                if (state.printers.isEmpty()) {
                    Text("No printers", style = metaStyle(), maxLines = 1)
                } else {
                    state.printers.take(4).forEach { printer ->
                        PrinterRow(printer, compact = true)
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                if (state.printers.size > 4) {
                    Text("+${state.printers.size - 4} more", style = footerStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FleetBoard(state: WidgetPresentation, active: WidgetPrinter?) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            FleetHeader(state)
            Spacer(GlanceModifier.height(10.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (active != null) {
                    ActiveHero(active, showMetrics = true)
                } else {
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.headline,
                            modifier = GlanceModifier.defaultWeight(),
                            style = heroTitleStyle(),
                            maxLines = 1,
                        )
                    }
                    Spacer(GlanceModifier.height(3.dp))
                    Text(state.summary, style = metaStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.height(13.dp))
                Text("PRINTERS", style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.height(7.dp))
                if (state.printers.isEmpty()) {
                    EmptyState()
                } else {
                    Column(GlanceModifier.fillMaxWidth()) {
                        state.printers.take(4).forEach { printer ->
                            PrinterWideRow(printer)
                            Spacer(GlanceModifier.height(7.dp))
                        }
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = state.printers.singleOrNull()?.lastSeenAt)
            }
        }
    }
}

@Composable
private fun ActiveHero(printer: WidgetPrinter, showMetrics: Boolean) {
    Column(GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(printer.displayStatus)
                    Spacer(GlanceModifier.width(7.dp))
                    Text(printer.name, style = heroTitleStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.height(3.dp))
                Text(
                    text = printer.fileName ?: printer.displayStatus.label,
                    style = metaStyle(),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.width(8.dp))
            printer.progress?.let {
                Text(
                    text = "$it%",
                    style = heroPercentStyle(),
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        ProgressBar(printerProgress(printer), color = widgetColors().accent)
        if (showMetrics) {
            Spacer(GlanceModifier.height(10.dp))
            MetricPair(
                leftLabel = "NOZZLE",
                leftValue = printer.nozzle?.let { "$it°" } ?: "—",
                rightLabel = "BED",
                rightValue = printer.bed?.let { "$it°" } ?: "—",
            )
        }
    }
}

@Composable
private fun FleetHeader(state: WidgetPresentation, trailing: String? = null) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("ZHOP", style = brandStyle())
        Spacer(GlanceModifier.width(7.dp))
        Text("FLEET", style = sectionLabelStyle())
        Spacer(GlanceModifier.defaultWeight())
        val text = trailing ?: when {
            state.printingCount > 0 -> "${state.printingCount} printing"
            state.printers.isEmpty() -> "NOT SET UP"
            else -> printerCountLabel(state.printers.size)
        }
        Text(text, style = headerMetaStyle(), maxLines = 1)
    }
}

@Composable
internal fun StatusPill(state: WidgetStatus) {
    Box(
        modifier = GlanceModifier
            .background(statusColor(state))
            .cornerRadius(20.dp)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(state.shortLabel.uppercase(), style = statusPillStyle(), maxLines = 1)
    }
}

@Composable
internal fun MetricPair(leftLabel: String, leftValue: String, rightLabel: String, rightValue: String) {
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        MetricTile(leftLabel, leftValue, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(8.dp))
        MetricTile(rightLabel, rightValue, GlanceModifier.defaultWeight())
    }
}

@Composable
internal fun MetricTile(label: String, value: String, modifier: GlanceModifier = GlanceModifier) {
    Column(
        modifier = modifier
            .background(widgetColors().surfaceRaised)
            .cornerRadius(12.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label.uppercase(), style = chipLabelStyle(), maxLines = 1)
        Spacer(GlanceModifier.height(2.dp))
        Text(value, style = metricValueStyle(), maxLines = 1)
    }
}

@Composable
internal fun PrinterMiniTile(printer: WidgetPrinter, modifier: GlanceModifier) {
    Column(
        modifier = modifier
            .background(widgetColors().surfaceRaised)
            .cornerRadius(12.dp)
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(printer.displayStatus)
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = printer.name,
                modifier = GlanceModifier.defaultWeight(),
                style = rowTitleStyle(),
                maxLines = 1,
            )
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = if (printer.displayStatus.isActive) printer.progress?.let { "$it%" } ?: printer.displayStatus.shortLabel
                else printer.displayStatus.shortLabel,
                style = metaStyle(),
                maxLines = 1,
            )
        }
        if (printer.displayStatus.isActive) {
            Spacer(GlanceModifier.height(5.dp))
            ProgressBar(printerProgress(printer), color = statusColor(printer.displayStatus))
        }
    }
}

@Composable
private fun PrinterWideRow(printer: WidgetPrinter) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(widgetColors().surfaceRaised)
            .cornerRadius(12.dp)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(printer.displayStatus)
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = printer.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = rowTitleStyle(),
                    maxLines = 1,
                )
                Text(
                    text = if (printer.displayStatus.isActive) printer.progress?.let { "$it%" } ?: printer.displayStatus.label
                    else printer.displayStatus.label,
                    style = metaStyle(),
                    maxLines = 1,
                )
            }
            if (printer.displayStatus.isActive) {
                Spacer(GlanceModifier.height(4.dp))
                ProgressBar(printerProgress(printer), color = statusColor(printer.displayStatus))
            }
        }
        Spacer(GlanceModifier.width(10.dp))
        Text(
            text = listOfNotNull(
                printer.nozzle?.let { "${it}°" },
                printer.bed?.let { "${it}°" },
            ).joinToString(" / ").ifBlank { "—" },
            style = metaStyle(),
            maxLines = 1,
        )
    }
}

@Composable
internal fun PrinterRow(printer: WidgetPrinter, compact: Boolean) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(printer.displayStatus)
        Spacer(GlanceModifier.width(7.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(
                text = printer.name,
                style = if (compact) metaStyle() else rowTitleStyle(),
                maxLines = 1,
            )
            if (printer.displayStatus.isActive) {
                Spacer(GlanceModifier.height(3.dp))
                ProgressBar(printerProgress(printer), color = statusColor(printer.displayStatus))
            }
        }
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = if (printer.displayStatus.isActive) printer.progress?.let { "$it%" } ?: printer.displayStatus.shortLabel
            else printer.displayStatus.shortLabel,
            style = metaStyle(),
            maxLines = 1,
        )
    }
}

@Composable
internal fun FooterRow(left: String, updated: Long?, showUpdated: Boolean = true) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(left, modifier = GlanceModifier.defaultWeight(), style = footerStyle(), maxLines = 1)
        if (showUpdated && updated != null && updated > 0) {
            Text("Seen ${contactTime(updated)}", style = footerStyle(), maxLines = 1)
        }
    }
}

@Composable
internal fun EmptyState() {
    Column(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("+", style = TextStyle(color = widgetColors().accent, fontSize = wfont(28f), fontWeight = FontWeight.Bold))
        Spacer(GlanceModifier.height(3.dp))
        Text("Add a printer", style = titleStyle(), maxLines = 1)
        Text("Open Zhop to get started", style = metaStyle(), maxLines = 1)
    }
}

@Composable
internal fun WidgetSurface(action: Action? = null, content: @Composable () -> Unit) {
    val colors = widgetColors()
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.border)
            .cornerRadius(26.dp)
            .clickable(action ?: actionStartActivity<MainActivity>()),
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(1.dp)
                .background(colors.background)
                .cornerRadius(25.dp),
        ) {
            content()
        }
    }
}

internal fun printerProgress(printer: WidgetPrinter): Int? =
    if (printer.displayStatus.isActive) printer.progress else (printer.progress ?: 0)

@Composable
internal fun ProgressBar(progress: Int?, color: ColorProvider? = null) {
    val colors = widgetColors()
    val barColor = color ?: colors.accent
    if (progress == null) {
        LinearProgressIndicator(
            modifier = GlanceModifier.fillMaxWidth().height(6.dp).cornerRadius(3.dp),
            color = barColor,
            backgroundColor = colors.surfaceRaised,
        )
    } else {
        LinearProgressIndicator(
            progress = progress / 100f,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp).cornerRadius(3.dp),
            color = barColor,
            backgroundColor = colors.surfaceRaised,
        )
    }
}

@Composable
internal fun StatusDot(state: WidgetStatus) {
    Box(
        modifier = GlanceModifier
            .size(8.dp)
            .cornerRadius(4.dp)
            .background(statusColor(state)),
    ) {}
}


@Composable
internal fun CardDivider() {
    Box(
        GlanceModifier
            .fillMaxWidth()
            .height(1.dp)
            .background(widgetColors().divider),
    ) {}
}

internal fun printerCountLabel(count: Int): String =
    if (count == 1) "1 printer" else "$count printers"

internal fun durationShort(seconds: Long): String {
    val minutes = (seconds / 60).coerceAtLeast(0)
    return when {
        minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
        minutes > 0 -> "${minutes}m"
        else -> "<1m"
    }
}


internal fun contactTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMillis))

@Composable
internal fun statusColor(state: WidgetStatus): ColorProvider {
    val colors = widgetColors()
    return when (state) {
        WidgetStatus.PRINTING,
        WidgetStatus.PREPARING -> colors.accent
        WidgetStatus.PAUSED -> colors.warning
        WidgetStatus.FAILED, WidgetStatus.AUTH_ERROR, WidgetStatus.PERMISSION_DENIED -> colors.danger
        WidgetStatus.IDLE,
        WidgetStatus.FINISHED -> colors.good
        else -> colors.muted
    }
}

@Composable
internal fun brandStyle() = TextStyle(
    color = widgetColors().accent,
    fontSize = wfont(11f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun titleStyle() = TextStyle(
    color = widgetColors().textPrimary,
    fontSize = wfont(15f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun rowTitleStyle() = TextStyle(
    color = widgetColors().textPrimary,
    fontSize = wfont(12f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun bigProgressStyle() = TextStyle(
    color = widgetColors().accent,
    fontSize = wfont(22f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun progressStyle() = TextStyle(
    color = widgetColors().accent,
    fontSize = wfont(14f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun metaStyle() = TextStyle(
    color = widgetColors().textSecondary,
    fontSize = wfont(11f),
)

@Composable
internal fun headerMetaStyle() = TextStyle(
    color = widgetColors().textSecondary,
    fontSize = wfont(10f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun sectionLabelStyle() = TextStyle(
    color = widgetColors().textSecondary,
    fontSize = wfont(9f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun heroTitleStyle() = TextStyle(
    color = widgetColors().textPrimary,
    fontSize = wfont(18f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun metricValueStyle() = TextStyle(
    color = widgetColors().textPrimary,
    fontSize = wfont(13f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun statusPillStyle() = TextStyle(
    color = widgetColors().onStatus,
    fontSize = wfont(9f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun heroPercentStyle() = TextStyle(
    color = widgetColors().accent,
    fontSize = wfont(30f),
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun footerStyle() = TextStyle(
    color = widgetColors().muted,
    fontSize = wfont(10f),
)

@Composable
internal fun chipLabelStyle() = TextStyle(
    color = widgetColors().textSecondary,
    fontSize = wfont(8f),
    fontWeight = FontWeight.Medium,
)

@Composable
internal fun chipValueStyle() = TextStyle(
    color = widgetColors().textPrimary,
    fontSize = wfont(11f),
    fontWeight = FontWeight.Medium,
)
