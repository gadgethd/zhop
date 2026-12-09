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
import androidx.compose.ui.res.stringResource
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
        null -> stringResource(R.string.printer_readiness_checking)
        PrintReadiness.READY -> stringResource(R.string.printer_readiness_ready)
        PrintReadiness.WARNING -> stringResource(R.string.printer_readiness_warning)
        PrintReadiness.BLOCKED -> stringResource(R.string.printer_readiness_blocked)
        PrintReadiness.UNKNOWN -> stringResource(R.string.printer_readiness_unknown)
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
        metadata.materials?.takeIf { it.isNotEmpty() }?.let { add(stringResource(R.string.printer_readiness_filament, it.sorted().joinToString())) }
        metadata.nozzleDiameterMm?.let { add(stringResource(R.string.printer_readiness_nozzle_size, it)) }
        metadata.nozzleTemperaturesC?.takeIf { it.isNotEmpty() }?.let { add(stringResource(R.string.printer_readiness_nozzle_temps, it.sorted().joinToString())) }
        metadata.bedTemperatureC?.let { add(stringResource(R.string.printer_readiness_bed, it)) }
        metadata.filamentGrams?.let { add(stringResource(R.string.printer_readiness_filament_grams, String.format(locale, "%.1f", it))) }
        metadata.layerCount?.let { add(stringResource(R.string.printer_readiness_layers, it)) }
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
                Text(if (expanded) stringResource(R.string.printer_diagnostics_hide) else stringResource(R.string.printer_diagnostics_show, messages.size))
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
                Text(stringResource(R.string.printer_diagnostic_code, explanation.rawCode), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(if (catalog == null) stringResource(R.string.printer_diagnostic_loading) else stringResource(R.string.printer_diagnostic_no_entry))
            }
            explanation.module?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(resources.getString(R.string.printer_error_code_clip_label), explanation.rawCode))
            }) { Text(stringResource(R.string.printer_diagnostic_copy_code, explanation.rawCode)) }
        } else {
            message.detail?.takeIf { it.isNotBlank() }?.let { Text(it) }
            if (driver == DriverType.MOONRAKER) moonrakerErrorAdvice(message)?.let { Text(it) }
        }
    }
}
