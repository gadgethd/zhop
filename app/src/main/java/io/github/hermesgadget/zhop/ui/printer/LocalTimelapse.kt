package io.github.hermesgadget.zhop.ui.printer

import android.os.Environment
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.hermesgadget.zhop.core.camera.CameraFrameSource
import io.github.hermesgadget.zhop.core.camera.Mp4TimelapseEncoder
import io.github.hermesgadget.zhop.core.camera.TimelapseRecorder
import io.github.hermesgadget.zhop.core.camera.TimelapseSample
import io.github.hermesgadget.zhop.core.camera.TimelapseStop
import io.github.hermesgadget.zhop.core.camera.TimelapseStore
import io.github.hermesgadget.zhop.core.camera.cameraViews
import io.github.hermesgadget.zhop.core.camera.timelapseJobKey
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.TimelapsePreferences
import io.github.hermesgadget.zhop.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

internal class LocalTimelapseState {
    var clips by mutableStateOf<List<File>>(emptyList())
    var capturing by mutableStateOf(false)
    var stop by mutableStateOf<TimelapseStop?>(null)
    var store by mutableStateOf<TimelapseStore?>(null)
    var cameraAvailable by mutableStateOf(false)
    var paused by mutableStateOf(false)
}

private data class CaptureTarget(val job: String, val preferences: TimelapsePreferences)

/** Mount once at printer-detail scope, outside the tab content. No background capture is started. */
@Composable
internal fun rememberLocalTimelapseState(
    printerId: String,
    snapshot: PrinterSnapshot,
    preferences: TimelapsePreferences,
): LocalTimelapseState {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember(printerId) { LocalTimelapseState() }
    val camera = snapshot.cameraViews().firstOrNull()
    val target = snapshot.timelapseJobKey()?.takeIf {
        snapshot.printerId == printerId && preferences.enabled && camera != null
    }?.let { CaptureTarget(it, preferences) }
    val currentCamera by rememberUpdatedState(camera)
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentTarget by rememberUpdatedState(target)
    val paused = snapshot.state == PrinterState.PAUSED
    LaunchedEffect(state, camera != null, paused) {
        state.cameraAvailable = camera != null
        state.paused = paused
    }
    LaunchedEffect(state, lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val store = withContext(Dispatchers.IO) {
                context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let { TimelapseStore(File(it, "timelapses")) }
            }
            state.store = store
            if (store == null) return@repeatOnLifecycle
            suspend fun refresh() {
                state.clips = withContext(Dispatchers.IO) { store.list(printerId) }
            }
            val recorder = TimelapseRecorder(store, Mp4TimelapseEncoder::open)
            try {
                snapshotFlow { currentTarget }.collectLatest { capture ->
                    // collectLatest joins the old capture before this read, including MP4 finalization.
                    refresh()
                    if (capture == null) return@collectLatest
                    state.stop = null
                    state.capturing = true
                    try {
                        state.stop = withContext(Dispatchers.IO) {
                            recorder.record(printerId, capture.preferences) {
                                if (currentTarget != capture || currentSnapshot.state != PrinterState.PRINTING) {
                                    TimelapseSample.Paused
                                } else {
                                    currentCamera?.let { CameraFrameSource.sample(it) } ?: TimelapseSample.Missing
                                }
                            }
                        }
                        refresh()
                    } finally {
                        state.capturing = false
                    }
                }
            } finally {
                state.capturing = false
            }
        }
    }
    return state
}

@Composable
internal fun LocalTimelapseControls(
    printerId: String,
    state: LocalTimelapseState,
    preferences: TimelapsePreferences,
    onPreferencesChanged: (TimelapsePreferences) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.cameraAvailable && state.clips.isEmpty() && !preferences.enabled) return
    var showIntervals by remember { mutableStateOf(false) }
    var deleting by remember(printerId) { mutableStateOf<File?>(null) }
    var playing by remember(printerId) { mutableStateOf<File?>(null) }
    var message by remember(printerId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SectionCard("Local timelapses", modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Records only while this printer is open in Zhop. Clips stay on this device.")
        Text(
            when {
                !preferences.enabled -> "Recording is off"
                state.store == null -> "Device storage is unavailable"
                state.stop == TimelapseStop.STORAGE_LIMIT -> "Storage limit reached. Delete a clip to make room."
                state.stop == TimelapseStop.CAMERA_LOST -> "Camera unavailable. Recording stopped."
                state.stop == TimelapseStop.FAILED -> "Couldn’t save the recording."
                state.stop == TimelapseStop.ALREADY_RECORDING -> "A recording is already open."
                state.capturing && state.paused -> "Recording paused"
                state.capturing -> "Recording timelapse"
                !state.cameraAvailable -> "No camera available"
                else -> "Waiting for a print"
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(
            enabled = preferences.enabled || (state.cameraAvailable && state.store != null),
            onClick = { onPreferencesChanged(preferences.copy(enabled = !preferences.enabled)) },
        ) { Text(if (preferences.enabled) "Turn off recording" else "Record while printing") }
        if (state.cameraAvailable) {
            TextButton(onClick = { showIntervals = true }, enabled = !state.capturing) {
                Text("One frame every ${preferences.sampleIntervalSeconds} s")
            }
            DropdownMenu(expanded = showIntervals, onDismissRequest = { showIntervals = false }) {
                for (seconds in listOf(5, 10, 15, 30, 60)) {
                    DropdownMenuItem(text = { Text("$seconds s") }, onClick = {
                        showIntervals = false
                        onPreferencesChanged(preferences.copy(sampleIntervalSeconds = seconds))
                    })
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        for (clip in state.clips) {
            val date = remember(clip) {
                val created = clip.name.substringBefore('-').toLongOrNull() ?: 0L
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(created))
            }
            Text(date, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { playing = clip }) { Text("Play") }
                TextButton(onClick = { deleting = clip }) { Text("Delete") }
            }
        }
    }
    deleting?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this clip?") },
            text = { Text("This removes the recording from this device.") },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep clip") } },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    val store = state.store ?: return@TextButton
                    scope.launch {
                        val (deleted, clips) = withContext(Dispatchers.IO) {
                            store.delete(printerId, clip.name) to store.list(printerId)
                        }
                        state.clips = clips
                        message = if (deleted) null else "Couldn’t delete this clip."
                    }
                }) { Text("Delete clip") }
            },
        )
    }
    playing?.let { clip -> LocalTimelapsePlayer(clip) { playing = null } }
}

@Composable
private fun LocalTimelapsePlayer(clip: File, onDismiss: () -> Unit) {
    var playbackFailed by remember(clip) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Local timelapse") },
        text = {
            if (playbackFailed) {
                Text("Couldn’t play this clip.")
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    factory = { context ->
                        VideoView(context).apply {
                            setMediaController(MediaController(context))
                            setOnErrorListener { _, _, _ -> playbackFailed = true; true }
                            setVideoPath(clip.absolutePath)
                            start()
                        }
                    },
                    onRelease = { it.stopPlayback() },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
