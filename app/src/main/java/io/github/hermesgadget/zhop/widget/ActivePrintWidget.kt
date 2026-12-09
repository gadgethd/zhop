package io.github.hermesgadget.zhop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import io.github.hermesgadget.zhop.R

/**
 * Dedicated active-print widget. It follows whichever printer is currently
 * printing, so it stays useful across a fleet without per-widget setup.
 */
class ActivePrintWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideWidgetContent(context) { state ->
            val active = state.activePrinters
            when {
                active.size > 1 -> ActivePrintList(active, state)
                active.size == 1 -> SinglePrinterContent(
                    active.first(),
                    state,
                    headerLabel = context.getString(R.string.widget_label_active),
                )
                else -> QuietActiveWidget(state)
            }
        }
    }
}

class ActivePrintWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ActivePrintWidget()
}

@Composable
private fun ActivePrintList(printers: List<WidgetPrinter>, state: WidgetPresentation) {
    val context = LocalContext.current
    val size = LocalSize.current
    if (size.height < 100.dp || size.width < 160.dp) {
        SinglePrinterContent(
            printers.first(),
            state,
            headerLabel = context.getString(R.string.widget_label_active),
        )
        return
    }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(context.getString(R.string.widget_brand), style = brandStyle())
                Spacer(GlanceModifier.width(7.dp))
                Text(context.getString(R.string.widget_label_active), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                Text(context.getString(R.string.widget_jobs_count, printers.size), style = sectionLabelStyle(), maxLines = 1)
            }
            Spacer(GlanceModifier.height(9.dp))
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                printers.take(3).forEach { printer ->
                    PrinterMiniTile(printer, GlanceModifier.fillMaxWidth())
                    Spacer(GlanceModifier.height(7.dp))
                }
            }
            FooterRow(left = context.getString(R.string.widget_open_zhop), updated = state.printers.singleOrNull()?.lastSeenAt)
        }
    }
}

@Composable
private fun QuietActiveTiny(state: WidgetPresentation) {
    val context = LocalContext.current
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(context.getString(R.string.widget_brand), style = brandStyle(), maxLines = 1)
                Spacer(GlanceModifier.width(5.dp))
                Text(context.getString(R.string.widget_label_active), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                Text(printerCountLabel(context, state.printers.size), style = metaStyle(), maxLines = 1)
            }
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = state.noActiveHeadline,
                style = titleStyle(),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuietActiveWidget(state: WidgetPresentation) {
    val context = LocalContext.current
    val size = LocalSize.current
    if (size.height < 100.dp || size.width < 160.dp) {
        QuietActiveTiny(state)
        return
    }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(context.getString(R.string.widget_brand), style = brandStyle())
                Spacer(GlanceModifier.width(7.dp))
                Text(context.getString(R.string.widget_label_active), style = sectionLabelStyle(), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                Text(printerCountLabel(context, state.printers.size), style = metaStyle(), maxLines = 1)
            }
            Spacer(GlanceModifier.height(if (size.height < 105.dp) 5.dp else 9.dp))
            Text(
                text = state.noActiveHeadline,
                style = heroTitleStyle(),
                maxLines = 1,
            )
            if (state.printers.isNotEmpty()) {
                Spacer(GlanceModifier.height(3.dp))
                Text(state.summary, style = metaStyle(), maxLines = 1)
                if (size.height >= 120.dp) {
                    Spacer(GlanceModifier.height(7.dp))
                    Column(GlanceModifier.fillMaxWidth()) {
                        state.printers.take(3).forEach { printer ->
                            PrinterMiniTile(printer, GlanceModifier.fillMaxWidth())
                            Spacer(GlanceModifier.height(7.dp))
                        }
                    }
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            FooterRow(left = context.getString(R.string.widget_open_zhop), updated = state.printers.singleOrNull()?.lastSeenAt)
        }
    }
}
