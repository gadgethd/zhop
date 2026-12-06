package io.github.hermesgadget.zhop.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.hermesgadget.zhop.MainActivity
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.widget.WidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Quick Settings entry point for the fleet. It shows the number of active
 * printers and opens Zhop; the actual controls stay in the app/notification.
 */
class ZhopTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listeningJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listeningJob?.cancel()
        listeningJob = scope.launch {
            val container = (application as ZhopApplication).container
            combine(container.repository.profiles, container.repository.snapshots) { profiles, snapshots ->
                WidgetState.from(profiles, snapshots)
            }.collect { state -> updateTile(state) }
        }
    }

    override fun onStopListening() {
        listeningJob?.cancel()
        listeningJob = null
        super.onStopListening()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile(state: WidgetState) {
        val tile = qsTile ?: return
        val active = state.active()
        tile.label = "Zhop"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_zhop)
        tile.state = if (state.printingCount() > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                state.printers.isEmpty() -> "Set up"
                active != null -> active.progress?.let { "${active.name} · $it%" }
                    ?: "${active.name} · ${statusWord(active.printerState)}"
                state.printers.all { it.printerState == PrinterState.OFFLINE } ->
                    "${state.printers.size} printers offline"
                else -> "${state.printers.size} printers idle"
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            tile.stateDescription = when {
                state.printers.isEmpty() -> "No printers configured"
                state.printingCount() > 0 -> "${state.printingCount()} printers printing"
                state.printers.all { it.printerState == PrinterState.OFFLINE } -> "All printers offline"
                else -> "All printers idle"
            }
        }
        tile.updateTile()
    }

    private fun statusWord(state: PrinterState): String = when (state) {
        PrinterState.PRINTING -> "Printing"
        PrinterState.PREPARING -> "Preparing"
        PrinterState.PAUSED -> "Paused"
        PrinterState.FINISHED -> "Finished"
        PrinterState.FAILED -> "Error"
        PrinterState.IDLE -> "Idle"
        PrinterState.OFFLINE -> "Offline"
        else -> "Unknown"
    }

    override fun onDestroy() {
        listeningJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
