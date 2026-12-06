package io.github.hermesgadget.zhop.core.preflight

import io.github.hermesgadget.zhop.core.gcode.DocumentMetadata
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrintMetadata
import io.github.hermesgadget.zhop.core.model.PrintReadiness
import io.github.hermesgadget.zhop.core.model.PrintReadinessResult
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.core.model.StartOptions
import kotlin.math.abs

/** Best-effort check of the selected file, printer, and feed path. No network or printer actions. */
object PrintPreflight {
    fun evaluate(
        file: PrintFile,
        printer: PrinterProfile?,
        snapshot: PrinterSnapshot?,
        document: DocumentMetadata = DocumentMetadata(),
        options: StartOptions = StartOptions(),
        nozzleDiameterMm: Double? = null,
        spoolman: SpoolmanStatus = SpoolmanStatus(),
        lowSpoolThresholdPercent: Int? = null,
        maxNozzleTemperatureC: Double? = null,
        maxBedTemperatureC: Double? = null,
    ): PrintReadinessResult {
        val metadata = document.metadata.let { m ->
            m.copy(filamentGrams = m.filamentGrams ?: file.filamentGrams
                ?.takeIf { it.isFinite() && it >= 0 }?.toDouble())
        }
        val blocked = buildList {
            val sourceName = file.path ?: file.name
            val gcode = sourceName.endsWith(".gcode", true)
            val archive = sourceName.endsWith(".3mf", true)
            if (file.id.isBlank() || file.sizeBytes == 0L || document.issue == DocumentMetadata.Issue.INVALID_FILE) {
                add("The selected file is empty or does not contain the expected print data.")
            } else if (when (printer?.driver) {
                    DriverType.MOONRAKER -> !gcode
                    // Bambuddy starts a library ID; its display title need not have an extension.
                    DriverType.BAMBUDDY -> file.id.toIntOrNull()?.let { it <= 0 } ?: true
                    else -> !gcode && !archive
                }) {
                add("This printer cannot start the selected file type.")
            }
            when {
                printer == null -> add("No printer is selected.")
                snapshot == null || snapshot.printerId != printer.id || !snapshot.isOnline -> add("The printer is not connected.")
                snapshot.isBusy -> add("The printer is already preparing or running a print.")
            }
        }
        if (blocked.isNotEmpty()) return PrintReadinessResult(PrintReadiness.BLOCKED, metadata, blocked)
        // The blocking checks above require both a selected printer and its online snapshot.
        checkNotNull(printer)
        checkNotNull(snapshot)
        val warnings = buildList {
            if (snapshot.state !in setOf(PrinterState.IDLE, PrinterState.FINISHED)) {
                add("The printer is not reporting an idle or finished state. Check it before starting.")
            }
            when (document.issue) {
                DocumentMetadata.Issue.LIMIT_REACHED -> add("Only part of the file could be inspected.")
                DocumentMetadata.Issue.UNREADABLE -> add("The file metadata could not be read.")
                else -> Unit
            }
            val requiredDiameter = metadata.nozzleDiameterMm
            if (requiredDiameter == null) {
                add("The file does not report a nozzle diameter.")
            } else if (nozzleDiameterMm == null || !nozzleDiameterMm.isFinite() || nozzleDiameterMm <= 0) {
                add("The printer's nozzle diameter is unknown. This file calls for $requiredDiameter mm.")
            } else if (abs(requiredDiameter - nozzleDiameterMm) > 0.001) {
                add("The file calls for a $requiredDiameter mm nozzle; the printer reports $nozzleDiameterMm mm.")
            }
            temperatureWarning("Nozzle", metadata.nozzleTemperaturesC?.maxOrNull(), maxNozzleTemperatureC)?.let(::add)
            temperatureWarning("Bed", metadata.bedTemperatureC, maxBedTemperatureC)?.let(::add)
            if (metadata.filamentGrams == null) add("The file does not report estimated filament use.")
            if (metadata.layerCount == null) add("The file does not report the layer count.")
            addAll(materialWarnings(metadata, printer, snapshot, options, spoolman, lowSpoolThresholdPercent))
        }
        val status = when {
            warnings.isEmpty() -> PrintReadiness.READY
            metadata.materials.isNullOrEmpty() && metadata.nozzleDiameterMm == null &&
                metadata.nozzleTemperaturesC == null && metadata.bedTemperatureC == null &&
                snapshot.state in setOf(PrinterState.IDLE, PrinterState.FINISHED) -> PrintReadiness.UNKNOWN
            else -> PrintReadiness.WARNING
        }
        return PrintReadinessResult(status, metadata, warnings)
    }
}

private fun temperatureWarning(label: String, required: Int?, limit: Double?): String? = when {
    required == null -> "The file does not report a ${label.lowercase()} temperature."
    limit != null && limit.isFinite() && required > limit -> "$label temperature in the file exceeds the printer's configured limit ($limit °C)."
    else -> null
}

private fun materialWarnings(
    metadata: PrintMetadata,
    printer: PrinterProfile,
    snapshot: PrinterSnapshot,
    options: StartOptions,
    spoolman: SpoolmanStatus,
    threshold: Int?,
): List<String> = buildList {
    val required = metadata.materials.orEmpty().map { it.trim().uppercase() }.filter(String::isNotEmpty).toSortedSet()
    if (required.isEmpty()) {
        add("The file does not report its filament type.")
        return@buildList
    }
    val usesAms = printer.driver != DriverType.MOONRAKER && options.useAms
    val trays = if (printer.driver == DriverType.MOONRAKER) emptyList() else snapshot.ams
        .filter { unit -> if (usesAms) unit.id >= 0 else unit.id == -1 }
        .flatMap { it.trays }.filter { it.exists }
    val path = if (usesAms) "AMS" else "external spool"
    for (material in required) {
        val matching = trays.filter { it.material?.trim()?.equals(material, ignoreCase = true) == true }
        if (matching.isEmpty()) {
            val inventory = spoolman.spools.filter { it.material?.trim()?.equals(material, ignoreCase = true) == true }
            when {
                trays.any { !it.material.isNullOrBlank() } -> add("$material was not found on the selected $path.")
                spoolman.enabled && spoolman.connected && inventory.isNotEmpty() -> {
                    val grams = metadata.filamentGrams
                    val allShort = required.size == 1 && grams != null && inventory.all {
                        val remaining = it.remainingWeight
                        remaining != null && remaining.isFinite() && remaining >= 0 && remaining < grams
                    }
                    if (allShort) add("Spoolman lists no $material spool with enough filament for this file.")
                    add("Spoolman lists $material, but Zhop cannot confirm it is loaded.")
                }
                spoolman.enabled && spoolman.connected && spoolman.spools.isNotEmpty() ->
                    add("Spoolman does not list $material. Check what is loaded on the printer.")
                else -> add("Zhop cannot confirm that $material is loaded.")
            }
        } else if (threshold != null && threshold in 0..100) {
            val levels = matching.map { it.remainingPercent?.takeIf { percent -> percent in 0..100 } }
            if (levels.none { it != null && it > threshold }) {
                if (levels.any { it == null }) add("Remaining $material on the selected $path is unknown.")
                else add("All matching $material spools are at or below $threshold% on the selected $path.")
            }
        }
    }
}

/** Values reported by Moonraker's read-only config view; do not substitute current heater targets. */
internal fun configuredNumber(config: String?, section: String, key: String): Double? {
    var currentSection = ""
    for (line in config.orEmpty().lineSequence()) {
        val text = line.substringBefore('#').substringBefore(';').trim()
        if (text.startsWith('[') && text.endsWith(']')) currentSection = text.substring(1, text.lastIndex)
        else if (currentSection.equals(section, ignoreCase = true)) {
            val equals = text.indexOf('=')
            val separator = if (equals >= 0) equals else text.indexOf(':')
            if (separator > 0 && text.substring(0, separator).trim().equals(key, ignoreCase = true)) {
                return text.substring(separator + 1).trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            }
        }
    }
    return null
}
