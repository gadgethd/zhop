package io.github.hermesgadget.zhop.ui.printer

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.diagnostics.HmsCatalog
import io.github.hermesgadget.zhop.core.diagnostics.moonrakerErrorAdvice
import io.github.hermesgadget.zhop.core.gcode.DocumentMetadata
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrintReadiness
import io.github.hermesgadget.zhop.core.model.PrintReadinessResult
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.StartOptions
import io.github.hermesgadget.zhop.core.preflight.PrintPreflight
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class PrintStartReview(
    val requestId: Long,
    val file: PrintFile,
    val printer: PrinterProfile?,
    private val document: DocumentMetadata,
    private val nozzleDiameterMm: Double?,
    private val maxNozzleTemperatureC: Double?,
    private val maxBedTemperatureC: Double?,
    private val spoolman: SpoolmanStatus,
    private val lowSpoolThresholdPercent: Int?,
) {
    val approval = PrintStartApproval()

    fun evaluate(snapshot: PrinterSnapshot?, options: StartOptions): PrintReadinessResult = PrintPreflight.evaluate(
        file, printer, snapshot, document, options, nozzleDiameterMm, spoolman, lowSpoolThresholdPercent,
        maxNozzleTemperatureC, maxBedTemperatureC,
    )
}

internal fun PrintReadinessResult.permitsStart(acknowledged: Boolean): Boolean = when (status) {
    PrintReadiness.READY -> true
    PrintReadiness.WARNING, PrintReadiness.UNKNOWN -> acknowledged
    PrintReadiness.BLOCKED -> false
}

/** One approval per dialog, and only for the report that was actually displayed. Called on main. */
internal class PrintStartApproval {
    private var consumed = false

    fun submit(
        shown: PrintReadinessResult,
        latest: PrintReadinessResult,
        acknowledged: Boolean,
        dispatch: () -> Unit,
    ): Boolean {
        if (consumed || shown != latest || !latest.permitsStart(acknowledged)) return false
        consumed = true
        dispatch()
        return true
    }
}

@Composable
internal fun PrintReadinessDetails(report: PrintReadinessResult?) {
    val headline = when (report?.status) {
        null -> "Checking print readiness…"
        PrintReadiness.READY -> "Ready based on available data"
        PrintReadiness.WARNING -> "Check before starting"
        PrintReadiness.BLOCKED -> "Cannot start"
        PrintReadiness.UNKNOWN -> "Readiness could not be verified"
    }
    Text(
        headline,
        style = MaterialTheme.typography.titleSmall,
        color = if (report?.status == PrintReadiness.BLOCKED) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
    )
    val metadata = report?.metadata ?: return
    val locale = LocalLocale.current.platformLocale
    report.reasons.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    val details = buildList {
        metadata.materials?.takeIf { it.isNotEmpty() }?.let { add("Filament: ${it.sorted().joinToString()}") }
        metadata.nozzleDiameterMm?.let { add("Nozzle size: $it mm") }
        metadata.nozzleTemperaturesC?.takeIf { it.isNotEmpty() }?.let { add("Nozzle: ${it.sorted().joinToString()} °C") }
        metadata.bedTemperatureC?.let { add("Bed: $it °C") }
        metadata.filamentGrams?.let { add("Estimated filament: ${String.format(locale, "%.1f", it)} g") }
        metadata.layerCount?.let { add("Layers: $it") }
    }
    details.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}

/** Drop this into the existing printer detail content. It performs no network requests. */
@Composable
internal fun PrinterDiagnosticsCard(profile: PrinterProfile?, snapshot: PrinterSnapshot, modifier: Modifier = Modifier) {
    val messages = snapshot.messages.filter { message ->
        message.severity != PrinterMessage.Severity.INFO || HmsCatalog.EMPTY.explain(message) != null
    }
    if (messages.isEmpty()) return
    var expanded by rememberSaveable(snapshot.printerId) { mutableStateOf(false) }
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide printer diagnostics" else "Show printer diagnostics (${messages.size})")
            }
            if (expanded) DiagnosticsMessages(profile?.driver, messages)
        }
    }
}

@Composable
private fun DiagnosticsMessages(driver: DriverType?, messages: List<PrinterMessage>) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val catalog by produceState<HmsCatalog?>(null, resources) {
        value = withContext(Dispatchers.IO) {
            try {
                resources.openRawResource(R.raw.hms_catalog).bufferedReader().use {
                    HmsCatalog.fromJson(it.readText())
                }
            } catch (_: IllegalArgumentException) {
                HmsCatalog.EMPTY
            } catch (_: IOException) {
                HmsCatalog.EMPTY
            }
        }
    }
    messages.forEach { message ->
        val explanation = if (driver == DriverType.MOONRAKER) null else (catalog ?: HmsCatalog.EMPTY).explain(message)
        val entry = explanation?.entry
        Text(entry?.title ?: message.title, style = MaterialTheme.typography.titleSmall)
        if (explanation != null) {
            if (entry != null) {
                Text(entry.likelyCause)
                Text(entry.suggestedAction)
                Text("Code: ${explanation.rawCode}", style = MaterialTheme.typography.bodySmall)
            } else {
                Text(if (catalog == null) "Loading offline explanations…" else "No catalog entry for this code.")
            }
            explanation.module?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Printer error code", explanation.rawCode))
            }) { Text("Copy code ${explanation.rawCode}") }
        } else {
            message.detail?.takeIf { it.isNotBlank() }?.let { Text(it) }
            if (driver == DriverType.MOONRAKER) moonrakerErrorAdvice(message)?.let { Text(it) }
        }
    }
}
