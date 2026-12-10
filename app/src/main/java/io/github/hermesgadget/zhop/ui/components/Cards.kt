package io.github.hermesgadget.zhop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.CardSize
import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState

@Composable
fun StateChip(snapshot: PrinterSnapshot, modifier: Modifier = Modifier) {
    val unknown = stringResource(R.string.common_unknown)
    val (label, container, content) = when {
        snapshot.connection == ConnectionStatus.AUTH_ERROR ->
            Triple(stringResource(R.string.components_state_auth), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        snapshot.connection == ConnectionStatus.CONNECTING ->
            Triple(stringResource(R.string.components_state_connecting), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        snapshot.connection == ConnectionStatus.OFFLINE || snapshot.state == PrinterState.OFFLINE ->
            Triple(stringResource(R.string.components_state_offline), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        snapshot.state == PrinterState.PRINTING ->
            Triple(stringResource(R.string.components_state_printing), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        snapshot.state == PrinterState.PAUSED ->
            Triple(stringResource(R.string.components_state_paused), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        snapshot.state == PrinterState.PREPARING ->
            Triple(stringResource(R.string.components_state_preparing), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        snapshot.state == PrinterState.FAILED ->
            Triple(stringResource(R.string.components_state_failed), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        snapshot.state == PrinterState.FINISHED ->
            Triple(stringResource(R.string.components_state_finished), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        snapshot.state == PrinterState.IDLE ->
            Triple(stringResource(R.string.components_state_idle), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        else -> Triple(snapshot.rawState.ifBlank { unknown }, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50), modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                if (snapshot.isOnline) Icons.Outlined.Print else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun MetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Thermostat, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("$label $value", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun PrinterCard(
    profile: PrinterProfile,
    snapshot: PrinterSnapshot,
    onClick: () -> Unit,
    onPauseResume: () -> Unit,
) {
    val accent = Color(profile.accentArgb ?: 0xFFFF7A1A)
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(accent))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(profile.driver.uiSpec().cardSubtitle),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StateChip(snapshot)
            }

            val primaryCamera = snapshot.webcams.firstOrNull()
            val cameraSnapshot = snapshot.cameraUrl ?: primaryCamera?.snapshotUrl
            if (profile.cardSize != CardSize.COMPACT && cameraSnapshot != null) {
                NetworkImage(
                    url = cameraSnapshot,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)),
                    live = snapshot.state == PrinterState.PRINTING || snapshot.state == PrinterState.PAUSED,
                    rotationDegrees = snapshot.cameraRotation.takeIf { it != 0 } ?: primaryCamera?.rotation ?: 0,
                    contentDescription = stringResource(R.string.components_printer_camera_description, profile.name),
                )
            }

            val job = snapshot.job
            if (job != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        job.displayName ?: job.filename,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val progress = job.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "${((job.progress ?: 0f) * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (job.remainingSeconds != null) {
                            Text(formatDuration(job.remainingSeconds), style = MaterialTheme.typography.labelLarge)
                        }
                        if (job.layer != null && job.totalLayers != null && job.totalLayers > 1) {
                            Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("${job.layer}/${job.totalLayers}", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                val idleLabel = when {
                    snapshot.connection == ConnectionStatus.CONNECTING -> stringResource(R.string.components_connecting)
                    !snapshot.isOnline -> stringResource(R.string.components_waiting_for_printer)
                    else -> stringResource(R.string.components_ready)
                }
                Text(
                    snapshot.stateMessage?.takeIf { !snapshot.isOnline } ?: idleLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (snapshot.temperatures.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    snapshot.temperatures.take(2).forEach {
                        MetricChip(it.label, "${it.current.toInt()}°")
                    }
                }
            }

            if (snapshot.isOnline && (snapshot.state == PrinterState.PRINTING || snapshot.state == PrinterState.PAUSED)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onPauseResume) {
                        Icon(
                            if (snapshot.state == PrinterState.PRINTING) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(
                                if (snapshot.state == PrinterState.PRINTING) R.string.common_pause
                                else R.string.common_resume,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            content()
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

