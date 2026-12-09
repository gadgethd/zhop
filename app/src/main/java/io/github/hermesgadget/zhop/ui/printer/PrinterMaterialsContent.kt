package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.AmsUnit
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.Spool
import io.github.hermesgadget.zhop.core.model.SpoolmanStatus
import io.github.hermesgadget.zhop.ui.components.EmptyState
import io.github.hermesgadget.zhop.ui.components.SectionCard

@Composable
fun PrinterMaterialsContent(viewModel: PrinterDetailViewModel, snapshot: PrinterSnapshot) {
    val spoolman by viewModel.spoolman.collectAsStateWithLifecycle()
    val loadingSpoolman by viewModel.loadingSpoolman.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadSpoolman() }
    MaterialsContent(snapshot, spoolman, loadingSpoolman, viewModel::execute)
}

@Composable
private fun MaterialsContent(
    snapshot: PrinterSnapshot,
    spoolman: SpoolmanStatus,
    loadingSpoolman: Boolean,
    onCommand: (PrinterCommand) -> Unit,
) {
    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (snapshot.ams.isEmpty()) {
            EmptyState(stringResource(R.string.printer_ams_none_title), stringResource(R.string.printer_ams_none_body))
        } else {
            snapshot.ams.forEach { unit -> AmsCard(unit, onCommand) }
        }
        if (spoolman.enabled) {
            SpoolmanCard(spoolman, loadingSpoolman)
        }
    }
}

@Composable
private fun SpoolmanCard(spoolman: SpoolmanStatus, loading: Boolean) {
    SectionCard(stringResource(R.string.printer_spoolman)) {
        when {
            loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            !spoolman.connected -> Text(stringResource(R.string.printer_spoolman_disconnected), color = MaterialTheme.colorScheme.onSurfaceVariant)
            spoolman.spools.isEmpty() -> Text(stringResource(R.string.printer_spoolman_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> spoolman.spools.forEach { spool -> SpoolRow(spool) }
        }
    }
}

@Composable
private fun SpoolRow(spool: Spool) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val argb = spool.colorHex?.removePrefix("#")?.toLongOrNull(16)?.let {
            if (it <= 0xFFFFFF) 0xFF000000L or it else it
        }
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (argb != null) Color(argb) else MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(Modifier.weight(1f)) {
            Text(spool.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(
                    spool.material,
                    spool.remainingWeight?.let { stringResource(R.string.printer_filament_grams, it) },
                    spool.location,
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AmsCard(unit: AmsUnit, onCommand: (PrinterCommand) -> Unit) {
    SectionCard(if (unit.id < 0) stringResource(R.string.printer_external_spool) else stringResource(R.string.printer_ams_name, unit.id + 1)) {
        unit.humidity?.let { Text(stringResource(R.string.printer_humidity, it), style = MaterialTheme.typography.labelSmall) }
        unit.temperature?.let { Text(stringResource(R.string.printer_temperature_celsius, it.toInt()), style = MaterialTheme.typography.labelSmall) }
        unit.trays.forEach { tray ->
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(tray.colorArgb ?: 0xFF777777)),
                )
                Column(Modifier.weight(1f)) {
                    Text(tray.material ?: stringResource(R.string.printer_tray_empty), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        tray.remainingPercent?.let { stringResource(R.string.printer_tray_remaining, it) } ?: stringResource(R.string.printer_tray_remaining_unknown),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = { onCommand(PrinterCommand.LoadAmsTray(tray.id)) }) {
                    Text(stringResource(R.string.printer_load))
                }
            }
        }
    }
}
