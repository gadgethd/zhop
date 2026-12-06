package io.github.hermesgadget.zhop.ui.printer

import android.content.Intent
import androidx.core.content.FileProvider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.HistoryEntry
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.QueueItem
import io.github.hermesgadget.zhop.core.model.Timelapse
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

    LaunchedEffect(Unit) {
        if (history.isEmpty() && queue.isEmpty()) viewModel.loadJobs()
        if (timelapses.isEmpty()) viewModel.loadTimelapses()
    }

    val playTimelapse: (Timelapse) -> Unit = { item ->
        scope.launch {
            val bytes = viewModel.timelapseBytes(item)
            if (bytes == null) {
                snackbar.showSnackbar("Timelapse unavailable")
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
                .onFailure { snackbar.showSnackbar("No app can open this timelapse") }
        }
    }

    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Jobs", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = {
                viewModel.loadJobs()
                viewModel.loadTimelapses()
            }) { Text("Refresh") }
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
            title = { Text("Print ${entry.fileName} again?") },
            text = { Text("This starts a new print on the selected printer.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingReprint = null
                    viewModel.reprintHistory(entry)
                }) { Text("Start print") }
            },
            dismissButton = { TextButton(onClick = { pendingReprint = null }) { Text("Cancel") } },
        )
    }

    if (pendingQueueStart) {
        AlertDialog(
            onDismissRequest = { pendingQueueStart = false },
            title = { Text("Start the print queue?") },
            text = { Text("The next queued job will start on this printer.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingQueueStart = false
                    viewModel.startQueue()
                }) { Text("Start queue") }
            },
            dismissButton = { TextButton(onClick = { pendingQueueStart = false }) { Text("Cancel") } },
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
    SectionCard("Queue") {
        if (queue.isEmpty()) {
            Text("Queue is empty", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Files added to the printer queue appear here.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onStart) { Text("Start queue") }
                if (canPause) TextButton(onClick = onPause) { Text("Pause queue") }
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
                            "${item.state} · position ${item.position + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onMove(item, -1) }, enabled = index > 0) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(onClick = { onMove(item, 1) }, enabled = index < queue.lastIndex) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move down")
                    }
                    TextButton(onClick = { onCancel(item) }) { Text("Remove") }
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
    SectionCard("Timelapse") {
        when {
            loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            timelapses.isEmpty() -> Text("No timelapses available", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text(if (item.mimeType.startsWith("video/")) "Play" else "View")
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(history: List<HistoryEntry>, onReprint: (HistoryEntry) -> Unit) {
    SectionCard("History") {
        if (history.isEmpty()) {
            Text("No print history", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                entry.filamentGrams?.let { "%.1f g".format(it) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onReprint(entry) }) { Text("Print again") }
                }
            }
        }
    }
}
