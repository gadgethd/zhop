package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.camera.cameraTemperatureText
import io.github.hermesgadget.zhop.core.camera.cameraViews
import io.github.hermesgadget.zhop.core.model.PrintJob
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.ui.components.LiveCamera
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.formatDuration
import io.github.hermesgadget.zhop.ui.webcam.WebcamViewer

@Composable
fun PrinterOverviewContent(
    profile: PrinterProfile?,
    snapshot: PrinterSnapshot,
    modifier: Modifier = Modifier,
    cameraTemperatureOverlayEnabled: Boolean = false,
    localTimelapseControls: (@Composable () -> Unit)? = null,
) {
    var showWebcam by remember { mutableStateOf(false) }
    val cameras = snapshot.cameraViews()
    val primaryCamera = cameras.firstOrNull()
    val overlay = snapshot.cameraTemperatureText(cameraTemperatureOverlayEnabled)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (primaryCamera != null) {
            LiveCamera(
                streamUrl = primaryCamera.streamUrl,
                snapshotUrl = primaryCamera.snapshotUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { showWebcam = true },
                rotationDegrees = primaryCamera.rotation,
                flipHorizontal = primaryCamera.flipH,
                flipVertical = primaryCamera.flipV,
                temperatureOverlay = overlay,
                contentDescription = stringResource(R.string.printer_camera_description, profile?.name ?: stringResource(R.string.printer_printer)),
            )
        }
        localTimelapseControls?.invoke()
        PrinterDiagnosticsCard(profile, snapshot, Modifier.padding(horizontal = 16.dp))
        NowPrinting(snapshot, Modifier.padding(horizontal = 16.dp))
        OverviewDetails(snapshot)
        Spacer(Modifier.height(24.dp))
    }

    if (showWebcam) {
        WebcamViewer(webcams = cameras, temperatureOverlay = overlay, onDismiss = { showWebcam = false })
    }
}

@Composable
private fun NowPrinting(snapshot: PrinterSnapshot, modifier: Modifier = Modifier) {
    val job = snapshot.job
    val active = snapshot.isBusy
    val title = when {
        active -> stringResource(R.string.printer_now_printing)
        job != null -> stringResource(R.string.printer_last_print)
        else -> stringResource(R.string.printer_current_job)
    }
    SectionCard(title, modifier.padding(vertical = 8.dp)) {
        if (job == null) {
            Text(
                if (snapshot.isOnline) stringResource(R.string.printer_no_active_job) else snapshot.stateMessage ?: stringResource(R.string.printer_printer_offline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            JobDetails(snapshot, job, active)
        }
    }
}

@Composable
private fun JobDetails(snapshot: PrinterSnapshot, job: PrintJob, active: Boolean) {
    Text(job.displayName ?: job.filename, style = MaterialTheme.typography.titleMedium)
    val progress = job.progress
    if (active && progress != null) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.printer_percent, (progress * 100).toInt()), style = MaterialTheme.typography.labelLarge)
            val elapsed = job.elapsedSeconds?.let { stringResource(R.string.printer_elapsed, formatDuration(it)) }
            val eta = job.remainingSeconds?.let { stringResource(R.string.printer_eta_left, formatDuration(it)) } ?: stringResource(R.string.printer_estimating)
            Text(listOfNotNull(elapsed, eta).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
        }
    } else {
        Text(
            if (snapshot.state == PrinterState.FINISHED) stringResource(R.string.printer_completed) else stateLabel(snapshot),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        job.elapsedSeconds?.let {
            Text(stringResource(R.string.printer_printed_in, formatDuration(it)), style = MaterialTheme.typography.labelMedium)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (job.layer != null && job.totalLayers != null && job.totalLayers > 1) {
            Text(stringResource(R.string.printer_job_layer, job.layer, job.totalLayers), style = MaterialTheme.typography.labelMedium)
        }
        job.filamentUsedGrams?.let { Text(stringResource(R.string.printer_filament_grams_label, "%.1f".format(it)), style = MaterialTheme.typography.labelMedium) }
        job.filamentUsedMm?.let {
            Text(stringResource(R.string.printer_filament_meters, "%.1f".format(it / 1000f)), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun OverviewDetails(snapshot: PrinterSnapshot) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(stringResource(R.string.printer_temperatures)) {
            if (snapshot.temperatures.isEmpty()) {
                Text(stringResource(R.string.printer_no_temperature_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                snapshot.temperatures.forEach { temperature ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(temperature.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (temperature.target > 0f) {
                                    stringResource(R.string.printer_temp_arrow, temperature.current.toInt(), temperature.target.toInt())
                                } else {
                                    stringResource(R.string.printer_temp_degrees, temperature.current.toInt())
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        if (temperature.target > 0f) {
                            val fraction = (temperature.current / temperature.target).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        SectionCard(stringResource(R.string.printer_machine)) {
            InfoRow(stringResource(R.string.printer_connection), if (snapshot.isOnline) stringResource(R.string.printer_online) else stringResource(R.string.printer_offline))
            InfoRow(stringResource(R.string.printer_state), stateLabel(snapshot))
            snapshot.speedPercent?.let { InfoRow(stringResource(R.string.printer_speed), stringResource(R.string.printer_percent, it)) }
            snapshot.fanPercent?.let { InfoRow(stringResource(R.string.printer_fan), stringResource(R.string.printer_percent, it)) }
            snapshot.lightOn?.let { InfoRow(stringResource(R.string.printer_chamber_light), if (it) stringResource(R.string.common_on) else stringResource(R.string.common_off)) }
            InfoRow(
                stringResource(R.string.printer_last_update),
                java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM)
                    .format(java.util.Date(snapshot.updatedAt)),
            )
        }
        if (snapshot.messages.isNotEmpty()) {
            SectionCard(stringResource(R.string.printer_alerts)) {
                snapshot.messages.forEach { message ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(message.title, style = MaterialTheme.typography.titleSmall)
                        message.detail?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun stateLabel(snapshot: PrinterSnapshot): String = when {
    snapshot.connection == io.github.hermesgadget.zhop.core.model.ConnectionStatus.AUTH_ERROR -> stringResource(R.string.printer_state_auth_failed)
    !snapshot.isOnline -> stringResource(R.string.printer_offline)
    snapshot.state == PrinterState.IDLE -> stringResource(R.string.printer_state_idle)
    snapshot.state == PrinterState.PREPARING -> stringResource(R.string.printer_state_preparing)
    snapshot.state == PrinterState.PRINTING -> stringResource(R.string.printer_state_printing)
    snapshot.state == PrinterState.PAUSED -> stringResource(R.string.printer_state_paused)
    snapshot.state == PrinterState.FINISHED -> stringResource(R.string.printer_state_finished)
    snapshot.state == PrinterState.FAILED -> stringResource(R.string.printer_state_failed)
    else -> snapshot.rawState.ifBlank { stringResource(R.string.common_unknown) }
}
