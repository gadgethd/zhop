package io.github.hermesgadget.zhop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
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

class ZhopWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        val cached = store.read()
        // The monitor/app owns the cache; a widget only renders it. Reading the
        // repository here created three writers and let a cold widget overwrite
        // good state with OFFLINE rows.
        val state = cached
        val appearance = readWidgetAppearance(context)
        provideContent {
            ZhopWidgetTheme(appearance) {
                WidgetBody(state)
            }
        }
    }
}

class ZhopWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZhopWidget()
}

@Composable
private fun WidgetBody(state: WidgetState) {
    val size = LocalSize.current
    val active = state.active()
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
private fun FleetTiny(state: WidgetState, active: WidgetPrinter?) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZHOP", style = brandStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                if (active != null) {
                    StatusDot(active.printerState)
                } else {
                    Text(printerCountLabel(state.printers.size), style = metaStyle(), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = active?.name ?: fleetHeadline(state),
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
private fun FleetCompact(state: WidgetState, active: WidgetPrinter?) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZHOP", style = brandStyle())
                Spacer(GlanceModifier.defaultWeight())
                if (active != null) {
                    StatusPill(active.printerState)
                } else {
                    Text("ALL QUIET", style = sectionLabelStyle(), maxLines = 1)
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
                        text = active.progress?.let { "$it%" } ?: statusLabel(active.printerState),
                        style = progressStyle(),
                    )
                }
                Spacer(GlanceModifier.height(5.dp))
                ProgressBar(printerProgress(active), color = widgetColors().accent)
            } else {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = fleetHeadline(state),
                        modifier = GlanceModifier.defaultWeight(),
                        style = titleStyle(),
                        maxLines = 1,
                    )
                    Text(printerCountLabel(state.printers.size), style = metaStyle(), maxLines = 1)
                }
                if (state.printers.isNotEmpty()) {
                    Spacer(GlanceModifier.height(3.dp))
                    Text(fleetSummary(state), style = metaStyle(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FleetMedium(state: WidgetState, active: WidgetPrinter?) {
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
                    Text(fleetHeadline(state), style = titleStyle(), maxLines = 1)
                    Spacer(GlanceModifier.height(3.dp))
                    Text(fleetSummary(state), style = metaStyle(), maxLines = 1)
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
                StatusPill(io.github.hermesgadget.zhop.core.model.PrinterState.IDLE)
            }
        }
    }
}

@Composable
private fun FleetCard(state: WidgetState, active: WidgetPrinter?) {
    val size = LocalSize.current
    val maxRows = if (size.height >= 260.dp) 4 else 3
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 15.dp)) {
            FleetHeader(state, trailing = printerCountLabel(state.printers.size).takeIf { state.printers.isNotEmpty() })
            Spacer(GlanceModifier.height(10.dp))
            if (active != null) {
                ActiveHero(active, showMetrics = true)
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(left = "Open Zhop", updated = state.updatedAt)
            } else {
                Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = fleetHeadline(state),
                            modifier = GlanceModifier.defaultWeight(),
                            style = heroTitleStyle(),
                            maxLines = 1,
                        )
                    }
                    if (state.printers.isNotEmpty()) {
                        Text(fleetSummary(state), style = metaStyle(), maxLines = 1)
                        Spacer(GlanceModifier.height(10.dp))
                        Column(GlanceModifier.fillMaxWidth()) {
                            state.printers.take(maxRows).forEach { printer ->
                                PrinterMiniTile(printer, GlanceModifier.fillMaxWidth())
                                Spacer(GlanceModifier.height(6.dp))
                            }
                        }
                        if (size.height >= 260.dp && state.printers.any { it.printerState == io.github.hermesgadget.zhop.core.model.PrinterState.IDLE }) {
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
                                Text("NO CONNECTION", style = sectionLabelStyle(), maxLines = 1)
                                Spacer(GlanceModifier.height(3.dp))
                                Text("Check power and network.", style = metaStyle(), maxLines = 1)
                            }
                        }
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    FooterRow(left = "Open Zhop", updated = state.updatedAt)
                }
            }
        }
    }
}

@Composable
private fun FleetWide(state: WidgetState, active: WidgetPrinter?) {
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
                        text = fleetHeadline(state),
                        style = if (compactLayout) titleStyle() else heroTitleStyle(),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(3.dp))
                    Text(fleetSummary(state), style = metaStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.defaultWeight())
                FooterRow(
                    left = "Open Zhop",
                    updated = state.updatedAt,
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
private fun FleetBoard(state: WidgetState, active: WidgetPrinter?) {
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
                            text = fleetHeadline(state),
                            modifier = GlanceModifier.defaultWeight(),
                            style = heroTitleStyle(),
                            maxLines = 1,
                        )
                    }
                    Spacer(GlanceModifier.height(3.dp))
                    Text(fleetSummary(state), style = metaStyle(), maxLines = 1)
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
                FooterRow(left = "Open Zhop", updated = state.updatedAt)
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
                    StatusPill(printer.printerState)
                    Spacer(GlanceModifier.width(7.dp))
                    Text(printer.name, style = heroTitleStyle(), maxLines = 1)
                }
                Spacer(GlanceModifier.height(3.dp))
                Text(
                    text = printer.fileName ?: statusLabel(printer.printerState),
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
private fun FleetHeader(state: WidgetState, trailing: String? = null) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("ZHOP", style = brandStyle())
        Spacer(GlanceModifier.width(7.dp))
        Text("FLEET", style = sectionLabelStyle())
        Spacer(GlanceModifier.defaultWeight())
        val text = trailing ?: when {
            state.printingCount() > 0 -> "${state.printingCount()} printing"
            state.printers.isEmpty() -> "NOT SET UP"
            else -> printerCountLabel(state.printers.size)
        }
        Text(text, style = headerMetaStyle(), maxLines = 1)
    }
}

@Composable
internal fun StatusPill(state: io.github.hermesgadget.zhop.core.model.PrinterState) {
    Box(
        modifier = GlanceModifier
            .background(statusColor(state))
            .cornerRadius(20.dp)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(statusLabel(state).uppercase(), style = statusPillStyle(), maxLines = 1)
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
            StatusDot(printer.printerState)
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = printer.name,
                modifier = GlanceModifier.defaultWeight(),
                style = rowTitleStyle(),
                maxLines = 1,
            )
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = if (printer.isActive) printer.progress?.let { "$it%" } ?: shortStateLabel(printer.printerState)
                else shortStateLabel(printer.printerState),
                style = metaStyle(),
                maxLines = 1,
            )
        }
        if (printer.isActive) {
            Spacer(GlanceModifier.height(5.dp))
            ProgressBar(printerProgress(printer), color = statusColor(printer.printerState))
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
        StatusDot(printer.printerState)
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
                    text = if (printer.isActive) printer.progress?.let { "$it%" } ?: statusLabel(printer.printerState)
                    else statusLabel(printer.printerState),
                    style = metaStyle(),
                    maxLines = 1,
                )
            }
            if (printer.isActive) {
                Spacer(GlanceModifier.height(4.dp))
                ProgressBar(printerProgress(printer), color = statusColor(printer.printerState))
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
        StatusDot(printer.printerState)
        Spacer(GlanceModifier.width(7.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(
                text = printer.name,
                style = if (compact) metaStyle() else rowTitleStyle(),
                maxLines = 1,
            )
            if (printer.isActive) {
                Spacer(GlanceModifier.height(3.dp))
                ProgressBar(printerProgress(printer), color = statusColor(printer.printerState))
            }
        }
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = if (printer.isActive) printer.progress?.let { "$it%" } ?: shortStateLabel(printer.printerState)
            else shortStateLabel(printer.printerState),
            style = metaStyle(),
            maxLines = 1,
        )
    }
}

@Composable
internal fun FooterRow(left: String, updated: Long, showUpdated: Boolean = true) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(left, modifier = GlanceModifier.defaultWeight(), style = footerStyle(), maxLines = 1)
        if (showUpdated) {
            Text(updatedLabel(updated), style = footerStyle(), maxLines = 1)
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
internal fun WidgetSurface(content: @Composable () -> Unit) {
    val colors = widgetColors()
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.border)
            .cornerRadius(26.dp)
            .clickable(actionStartActivity<MainActivity>()),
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
    if (printer.isActive) printer.progress else (printer.progress ?: 0)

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
internal fun StatusDot(state: io.github.hermesgadget.zhop.core.model.PrinterState) {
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

internal fun shortStateLabel(state: io.github.hermesgadget.zhop.core.model.PrinterState): String =
    when (state) {
        io.github.hermesgadget.zhop.core.model.PrinterState.PRINTING -> "Printing"
        io.github.hermesgadget.zhop.core.model.PrinterState.PREPARING -> "Prep"
        io.github.hermesgadget.zhop.core.model.PrinterState.PAUSED -> "Paused"
        io.github.hermesgadget.zhop.core.model.PrinterState.FINISHED -> "Done"
        io.github.hermesgadget.zhop.core.model.PrinterState.FAILED -> "Error"
        io.github.hermesgadget.zhop.core.model.PrinterState.IDLE -> "Idle"
        io.github.hermesgadget.zhop.core.model.PrinterState.OFFLINE -> "Off"
        else -> "—"
    }

internal fun fleetHeadline(state: WidgetState): String = when {
    state.printers.isEmpty() -> "Add a printer"
    state.printers.all { it.printerState == io.github.hermesgadget.zhop.core.model.PrinterState.OFFLINE } ->
        if (state.printers.size == 1) "Printer offline" else "Printers offline"
    else -> "All quiet"
}

internal fun printerCountLabel(count: Int): String =
    if (count == 1) "1 printer" else "$count printers"

internal fun fleetSummary(state: WidgetState): String {
    val idle = state.idleCount()
    val offline = state.printers.count {
        it.printerState == io.github.hermesgadget.zhop.core.model.PrinterState.OFFLINE
    }
    return listOfNotNull(
        "$idle idle".takeIf { idle > 0 },
        "$offline offline".takeIf { offline > 0 },
    ).joinToString(" · ").ifBlank { "${state.printers.size} printers" }
}

internal fun statusLabel(state: io.github.hermesgadget.zhop.core.model.PrinterState): String =
    when (state) {
        io.github.hermesgadget.zhop.core.model.PrinterState.PRINTING -> "Printing"
        io.github.hermesgadget.zhop.core.model.PrinterState.PREPARING -> "Preparing"
        io.github.hermesgadget.zhop.core.model.PrinterState.PAUSED -> "Paused"
        io.github.hermesgadget.zhop.core.model.PrinterState.FINISHED -> "Finished"
        io.github.hermesgadget.zhop.core.model.PrinterState.FAILED -> "Error"
        io.github.hermesgadget.zhop.core.model.PrinterState.IDLE -> "Idle"
        io.github.hermesgadget.zhop.core.model.PrinterState.OFFLINE -> "Offline"
        else -> "Unknown"
    }

internal fun durationShort(seconds: Long): String {
    val minutes = (seconds / 60).coerceAtLeast(0)
    return when {
        minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
        minutes > 0 -> "${minutes}m"
        else -> "<1m"
    }
}


internal fun updatedLabel(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Waiting for printer data"
    val ageMinutes = ((System.currentTimeMillis() - epochMillis) / 60_000).coerceAtLeast(0)
    return when {
        ageMinutes < 1 -> "Updated just now"
        ageMinutes < 60 -> "Updated ${ageMinutes}m ago"
        else -> "Updated ${ageMinutes / 60}h ago"
    }
}

@Composable
internal fun statusColor(state: io.github.hermesgadget.zhop.core.model.PrinterState): ColorProvider {
    val colors = widgetColors()
    return when (state) {
        io.github.hermesgadget.zhop.core.model.PrinterState.PRINTING,
        io.github.hermesgadget.zhop.core.model.PrinterState.PREPARING -> colors.accent
        io.github.hermesgadget.zhop.core.model.PrinterState.PAUSED -> colors.warning
        io.github.hermesgadget.zhop.core.model.PrinterState.FAILED -> colors.danger
        io.github.hermesgadget.zhop.core.model.PrinterState.IDLE,
        io.github.hermesgadget.zhop.core.model.PrinterState.FINISHED -> colors.good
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
