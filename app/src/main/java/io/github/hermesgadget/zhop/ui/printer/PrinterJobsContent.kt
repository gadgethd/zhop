package io.github.hermesgadget.zhop.ui.printer

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.formatDuration
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PrinterJobsContent(
    viewModel: PrinterDetailViewModel,
    snapshot: PrinterSnapshot,
    snackbar: SnackbarHostState,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val loading by viewModel.loadingJobs.collectAsStateWithLifecycle()
    val timelapses by viewModel.timelapses.collectAsStateWithLifecycle()
    val loadingTimelapses by viewModel.loadingTimelapses.collectAsStateWithLifecycle()
    var pendingReprint by remember { mutableStateOf<HistoryEntry?>(null) }
    var pendingQueueStart by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timelapseUnavailable = stringResource(R.string.printer_timelapse_unavailable)
    val noAppTimelapse = stringResource(R.string.printer_no_app_timelapse)

    LaunchedEffect(Unit) {
        if (history.isEmpty() && queue.isEmpty()) viewModel.loadJobs()
        if (timelapses.isEmpty()) viewModel.loadTimelapses()
    }

    val playTimelapse: (Timelapse) -> Unit = { item ->
        scope.launch {
            val bytes = viewModel.timelapseBytes(item)
            if (bytes == null) {
                snackbar.showSnackbar(timelapseUnavailable)
                return@launch
            }
            val directory = File(context.cacheDir, "timelapse").apply { mkdirs() }
            val fileName = item.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(directory, fileName)
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, item.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { context.startActivity(intent) }
                .onFailure { snackbar.showSnackbar(noAppTimelapse) }
        }
    }

    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.printer_tab_jobs), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = {
                viewModel.loadJobs()
                viewModel.loadTimelapses()
            }) { Text(stringResource(R.string.common_refresh)) }
        }
        if (loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        QueueCard(
            queue = queue,
            canPause = Capability.QUEUE_PAUSE in snapshot.capabilities,
            onStart = { pendingQueueStart = true },
            onPause = viewModel::pauseQueue,
            onMove = viewModel::moveQueueItem,
            onCancel = viewModel::cancelQueueItem,
        )
        profile?.let { ScheduledPrintsCard(it) }
        TimelapseCard(timelapses, loadingTimelapses, playTimelapse)
        HistoryCard(history, onReprint = { pendingReprint = it })
    }

    pendingReprint?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingReprint = null },
            title = { Text(stringResource(R.string.printer_reprint_title, entry.fileName)) },
            text = { Text(stringResource(R.string.printer_reprint_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingReprint = null
                    viewModel.reprintHistory(entry)
                }) { Text(stringResource(R.string.printer_start_print)) }
            },
            dismissButton = { TextButton(onClick = { pendingReprint = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (pendingQueueStart) {
        AlertDialog(
            onDismissRequest = { pendingQueueStart = false },
            title = { Text(stringResource(R.string.printer_start_queue_title)) },
            text = { Text(stringResource(R.string.printer_start_queue_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingQueueStart = false
                    viewModel.startQueue()
                }) { Text(stringResource(R.string.printer_start_queue)) }
            },
            dismissButton = { TextButton(onClick = { pendingQueueStart = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun QueueCard(
    queue: List<QueueItem>,
    canPause: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onMove: (QueueItem, Int) -> Unit,
    onCancel: (QueueItem) -> Unit,
) {
    SectionCard(stringResource(R.string.printer_queue)) {
        if (queue.isEmpty()) {
            Text(stringResource(R.string.printer_queue_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.printer_queue_empty_body),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onStart) { Text(stringResource(R.string.printer_start_queue)) }
                if (canPause) TextButton(onClick = onPause) { Text(stringResource(R.string.printer_pause_queue)) }
            }
            queue.forEachIndexed { index, item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.printer_queue_position, item.state, item.position + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onMove(item, -1) }, enabled = index > 0) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = stringResource(R.string.printer_move_up))
                    }
                    IconButton(onClick = { onMove(item, 1) }, enabled = index < queue.lastIndex) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = stringResource(R.string.printer_move_down))
                    }
                    TextButton(onClick = { onCancel(item) }) { Text(stringResource(R.string.common_remove)) }
                }
            }
        }
    }
}

@Composable
private fun TimelapseCard(
    timelapses: List<Timelapse>,
    loading: Boolean,
    onPlay: (Timelapse) -> Unit,
) {
    SectionCard(stringResource(R.string.printer_timelapse)) {
        when {
            loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            timelapses.isEmpty() -> Text(stringResource(R.string.printer_no_timelapses), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> timelapses.forEach { item ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onPlay(item) }) {
                        Text(if (item.mimeType.startsWith("video/")) stringResource(R.string.printer_play) else stringResource(R.string.printer_view))
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(history: List<HistoryEntry>, onReprint: (HistoryEntry) -> Unit) {
    SectionCard(stringResource(R.string.printer_history)) {
        if (history.isEmpty()) {
            Text(stringResource(R.string.printer_no_history), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            history.forEach { entry ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val whenText = entry.startedAtEpochSeconds?.let {
                            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                .format(java.util.Date(it * 1000))
                        }
                        Text(
                            listOfNotNull(
                                entry.status,
                                whenText,
                                entry.durationSeconds?.let { formatDuration(it) },
                                entry.filamentGrams?.let { stringResource(R.string.printer_filament_grams_short, it) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onReprint(entry) }) { Text(stringResource(R.string.printer_print_again)) }
                }
            }
        }
    }
}
