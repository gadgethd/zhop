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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.hermesgadget.zhop.R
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
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val deleteClipFailed = stringResource(R.string.printer_delete_clip_failed)
    SectionCard(stringResource(R.string.printer_local_timelapses), modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.printer_timelapse_body))
        Text(
            when {
                !preferences.enabled -> stringResource(R.string.printer_recording_off)
                state.store == null -> stringResource(R.string.printer_storage_unavailable)
                state.stop == TimelapseStop.STORAGE_LIMIT -> stringResource(R.string.printer_storage_limit)
                state.stop == TimelapseStop.CAMERA_LOST -> stringResource(R.string.printer_camera_unavailable_stopped)
                state.stop == TimelapseStop.FAILED -> stringResource(R.string.printer_recording_save_failed)
                state.stop == TimelapseStop.ALREADY_RECORDING -> stringResource(R.string.printer_recording_already_open)
                state.capturing && state.paused -> stringResource(R.string.printer_recording_paused)
                state.capturing -> stringResource(R.string.printer_recording_active)
                !state.cameraAvailable -> stringResource(R.string.printer_no_camera)
                else -> stringResource(R.string.printer_waiting_for_print)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(
            enabled = preferences.enabled || (state.cameraAvailable && state.store != null),
            onClick = { onPreferencesChanged(preferences.copy(enabled = !preferences.enabled)) },
        ) { Text(if (preferences.enabled) stringResource(R.string.printer_turn_off_recording) else stringResource(R.string.printer_record_while_printing)) }
        if (state.cameraAvailable) {
            TextButton(onClick = { showIntervals = true }, enabled = !state.capturing) {
                Text(stringResource(R.string.printer_frame_every, preferences.sampleIntervalSeconds))
            }
            DropdownMenu(expanded = showIntervals, onDismissRequest = { showIntervals = false }) {
                for (seconds in listOf(5, 10, 15, 30, 60)) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.printer_seconds, seconds)) }, onClick = {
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
                TextButton(onClick = { playing = clip }) { Text(stringResource(R.string.printer_play)) }
                TextButton(onClick = { deleting = clip }) { Text(stringResource(R.string.common_delete)) }
            }
        }
    }
    deleting?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.printer_delete_clip_title)) },
            text = { Text(stringResource(R.string.printer_delete_clip_body)) },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.printer_keep_clip)) } },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    val store = state.store ?: return@TextButton
                    scope.launch {
                        val (deleted, clips) = withContext(Dispatchers.IO) {
                            store.delete(printerId, clip.name) to store.list(printerId)
                        }
                        state.clips = clips
                        message = if (deleted) null else deleteClipFailed
                    }
                }) { Text(stringResource(R.string.printer_delete_clip)) }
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
        title = { Text(stringResource(R.string.printer_local_timelapse)) },
        text = {
            if (playbackFailed) {
                Text(stringResource(R.string.printer_play_clip_failed))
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}
