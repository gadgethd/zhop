package io.github.hermesgadget.zhop.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.data.AppSettings
import io.github.hermesgadget.zhop.MainActivity
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterMessage
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.ui.components.SnapshotLoader
import io.github.hermesgadget.zhop.widget.WidgetPublisher
import io.github.hermesgadget.zhop.widget.WidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Local-only background monitor. There is no FCM/cloud path: the service runs
 * while the phone keeps the app installed and posts local Android notifications
 * when a printer changes state. It is intentionally started/stopped by the user.
 */
class PrinterMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private val lastStates = mutableMapOf<String, PrinterState>()
    private val lastProgress = mutableMapOf<String, Int>()
    private val lastMessages = mutableMapOf<String, String?>()
    private val lastStatusMessages = mutableMapOf<String, String?>()
    @Volatile private var settings = AppSettings()
    private var settingsJob: Job? = null
    private lateinit var widgetPublisher: WidgetPublisher

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val container = (application as ZhopApplication).container
        widgetPublisher = container.widgetPublisher
        settingsJob = scope.launch {
            container.settingsStore.settings.collect { settings = it }
        }
        startForeground(SUMMARY_ID, summaryNotification(emptyList()))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> runNotificationCommand(intent, PrinterCommand.Pause)
            ACTION_RESUME -> runNotificationCommand(intent, PrinterCommand.Resume)
        }
        val container = (application as ZhopApplication).container
        scope.launch {
            val enabled = container.settingsStore.settings.first().monitoringEnabled
            if (!enabled) { stopSelf() }
        }
        if (monitorJob == null) {
            monitorJob = scope.launch {
                container.repository.snapshots.collectLatest { snapshots ->
                    updateSummary(snapshots.values.toList())
                    snapshots.values.forEach { snapshot -> handle(snapshot) }
                }
            }
        }
        // A user-disabled monitor must not be resurrected by the OS. The app
        // explicitly starts it when the setting is on.
        return START_NOT_STICKY
    }

    private fun handle(snapshot: PrinterSnapshot) {
        val repository = (application as ZhopApplication).container.repository
        val name = repository.profile(snapshot.printerId)?.name ?: "Printer"
        val previousState = lastStates.put(snapshot.printerId, snapshot.state)
        val stateChanged = previousState != null && previousState != snapshot.state
        val severeMessage = severeMessage(snapshot)
        val failureMessage = severeMessage ?: snapshot.stateMessage?.trim()?.takeIf { it.isNotBlank() }
        val previousMessage = lastMessages.put(snapshot.printerId, severeMessage)
        val statusMessage = statusMessage(snapshot)
        val previousStatus = lastStatusMessages.put(snapshot.printerId, statusMessage)
        val notify = settings

        if (stateChanged) {
            when (snapshot.state) {
                PrinterState.PRINTING -> {
                    if (previousState == PrinterState.PAUSED) {
                        if (notify.notifyPrintPaused) {
                            notifyEvent(name, "Print resumed", snapshot, NotificationEvent.RESUMED)
                        }
                    } else {
                        lastProgress[snapshot.printerId] = 0
                        if (notify.notifyPrintStarted) {
                            notifyEvent(name, "Print started", snapshot, NotificationEvent.STARTED)
                        }
                    }
                }
                PrinterState.PAUSED -> if (notify.notifyPrintPaused) {
                    notifyEvent(name, "Print paused", snapshot, NotificationEvent.PAUSED)
                }
                PrinterState.FINISHED -> {
                    cancelProgress(snapshot.printerId)
                    if (notify.notifyPrintFinished) {
                        notifyEvent(name, "Print finished", snapshot, NotificationEvent.FINISHED)
                    }
                }
                PrinterState.FAILED -> {
                    cancelProgress(snapshot.printerId)
                    if (notify.notifyErrors) {
                        notifyEvent(
                            name,
                            failureMessage ?: "Print failed",
                            snapshot,
                            NotificationEvent.ERROR,
                            highPriority = true,
                        )
                    }
                }
                else -> Unit
            }
        }

        // State events already carry the failure text; only message-only changes
        // get a separate warning so a failure does not arrive twice.
        if (!stateChanged && previousState != null && severeMessage != null &&
            severeMessage != previousMessage && snapshot.isOnline
        ) {
            if (notify.notifyErrors) {
                notifyEvent(name, severeMessage, snapshot, NotificationEvent.ERROR)
            }
        } else if (!stateChanged && previousState != null && statusMessage != null &&
            statusMessage != previousStatus && snapshot.isOnline && notify.notifyStatusMessages
        ) {
            notifyEvent(name, statusMessage, snapshot, NotificationEvent.STATUS)
        }

        if (snapshot.state !in setOf(PrinterState.PRINTING, PrinterState.PREPARING, PrinterState.PAUSED)) {
            cancelProgress(snapshot.printerId)
        }

        if (snapshot.state == PrinterState.PRINTING) {
            val step = notify.progressNotifyStep.coerceIn(5, 50)
            val percent = ((snapshot.job?.progress ?: 0f) * 100).toInt().coerceIn(0, 99)
            val bucket = percent / step * step
            val previousBucket = lastProgress.put(snapshot.printerId, bucket)
            if (notify.notifyProgress && previousBucket != null &&
                bucket > previousBucket && bucket >= step && bucket < 100
            ) {
                notifyEvent(name, "$percent% complete", snapshot, NotificationEvent.PROGRESS)
            }
        } else {
            lastProgress[snapshot.printerId] = 0
        }
    }

    private fun updateSummary(snapshots: List<PrinterSnapshot>) {
        val repository = (application as ZhopApplication).container.repository
        val profiles = repository.profiles.value
        val state = WidgetState.from(profiles, snapshots.associateBy { it.printerId })
        scope.launch { widgetPublisher.publish(state) }
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(SUMMARY_ID, summaryNotification(snapshots))
    }

    private fun summaryNotification(snapshots: List<PrinterSnapshot>): Notification {
        val repository = (application as ZhopApplication).container.repository
        val profiles = repository.profiles.value
        val state = WidgetState.from(profiles, snapshots.associateBy { it.printerId })
        val active = state.active()
        val activeSnapshot = active?.let { printer ->
            snapshots.firstOrNull { it.printerId == printer.id }
        }
        val failedCount = state.printers.count { it.printerState == PrinterState.FAILED }
        val offlineCount = state.printers.count { it.printerState == PrinterState.OFFLINE }
        val title = when {
            failedCount > 0 -> "Zhop · printer needs attention"
            state.printingCount() > 1 -> "Zhop · ${state.printingCount()} printers printing"
            active?.printerState == PrinterState.PRINTING -> "Zhop is printing"
            active?.printerState == PrinterState.PAUSED -> "Zhop is paused"
            active?.printerState == PrinterState.PREPARING -> "Zhop is preparing"
            else -> "Zhop"
        }
        val text = when {
            failedCount > 0 -> if (failedCount == 1) "1 printer needs attention" else "$failedCount printers need attention"
            active == null && state.printers.isEmpty() -> "Starting printer monitor"
            active == null && offlineCount == state.printers.size ->
                "${state.printers.size} printer${if (state.printers.size == 1) "" else "s"} offline"
            active == null -> "${state.printers.size} printers monitored · all quiet"
            else -> buildString {
                append(active.name)
                active.progress?.let { append(" · $it%") }
                active.remainingSeconds?.let { append(" · ${remainingLabel(it)}") }
            }
        }
        val detail = when {
            active == null -> null
            active.fileName != null -> "${active.name} · ${active.fileName}"
            else -> active.name
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_zhop)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (active != null) {
            builder.setSubText(active.name)
        }
        if (detail != null) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        }
        if (active != null) {
            val progress = active.progress
            builder.setProgress(100, progress ?: 0, progress == null)
            val canPauseResume = Capability.PAUSE_RESUME in (activeSnapshot?.capabilities ?: emptySet())
            when {
                canPauseResume && active.printerState == PrinterState.PRINTING ->
                    builder.addAction(
                        android.R.drawable.ic_media_pause,
                        "Pause",
                        notificationAction(ACTION_PAUSE, active.id),
                    )
                canPauseResume && active.printerState == PrinterState.PAUSED ->
                    builder.addAction(
                        android.R.drawable.ic_media_play,
                        "Resume",
                        notificationAction(ACTION_RESUME, active.id),
                    )
            }
        }
        return builder.build()
    }

    private fun notificationAction(action: String, printerId: String): PendingIntent =
        PendingIntent.getService(
            this,
            (action + printerId).hashCode(),
            Intent(this, PrinterMonitorService::class.java)
                .setAction(action)
                .putExtra(EXTRA_PRINTER_ID, printerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun runNotificationCommand(intent: Intent, command: PrinterCommand) {
        val printerId = intent.getStringExtra(EXTRA_PRINTER_ID) ?: return
        val repository = (application as ZhopApplication).container.repository
        scope.launch { repository.execute(printerId, command) }
    }

    private fun remainingLabel(seconds: Long): String {
        val minutes = (seconds / 60).coerceAtLeast(0)
        return when {
            minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m left"
            minutes > 0 -> "${minutes}m left"
            else -> "finishing"
        }
    }

    private fun severeMessage(snapshot: PrinterSnapshot): String? {
        val severe = snapshot.messages.firstOrNull { it.severity == PrinterMessage.Severity.ERROR }
            ?: snapshot.messages.firstOrNull { it.severity == PrinterMessage.Severity.WARNING }
        val fromMessages = severe?.let { message ->
            listOfNotNull(
                message.title.takeIf { it.isNotBlank() },
                message.detail?.takeIf { it.isNotBlank() },
            ).joinToString(": ")
        }?.trim()?.takeIf { it.isNotBlank() }
        if (fromMessages != null) return fromMessages
        if (snapshot.state == PrinterState.FAILED) {
            return snapshot.stateMessage?.trim()?.takeIf { it.isNotBlank() }
        }
        // Some drivers put an error or warning in stateMessage without raising
        // the dedicated severity list. Do not turn ordinary status text (layer
        // numbers, "heating") into an error notification.
        val status = snapshot.stateMessage?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lower = status.lowercase()
        return status.takeIf {
            ERROR_HINTS.any { hint -> hint in lower }
        }
    }

    private fun statusMessage(snapshot: PrinterSnapshot): String? =
        snapshot.stateMessage?.trim()?.takeIf { it.isNotBlank() }
            ?: snapshot.messages.firstOrNull { it.title == "Printer message" }
                ?.detail?.trim()?.takeIf { it.isNotBlank() }

    private fun notifyEvent(
        name: String,
        text: String,
        snapshot: PrinterSnapshot,
        event: NotificationEvent,
        highPriority: Boolean = false,
    ) {
        if (snapshot.state == PrinterState.OFFLINE) return
        scope.launch {
            val options = settings
            if (!eventEnabled(event, options)) return@launch
            val bitmap = if (options.notifyCameraImage) cameraBitmap(snapshot) else null
            // Do not post a stale progress/start card if the printer moved on
            // while the camera frame was downloading. Terminal events are still
            // delivered if the driver briefly reports FINISHED before IDLE.
            val terminal = event == NotificationEvent.FINISHED || event == NotificationEvent.ERROR
            if (!terminal && lastStates[snapshot.printerId] != snapshot.state) return@launch
            postNotification(name, text, snapshot, event, bitmap, highPriority)
        }
    }

    private fun eventEnabled(event: NotificationEvent, options: AppSettings): Boolean = when (event) {
        NotificationEvent.STARTED -> options.notifyPrintStarted
        NotificationEvent.PAUSED, NotificationEvent.RESUMED -> options.notifyPrintPaused
        NotificationEvent.FINISHED -> options.notifyPrintFinished
        NotificationEvent.ERROR -> options.notifyErrors
        NotificationEvent.STATUS -> options.notifyStatusMessages
        NotificationEvent.PROGRESS -> options.notifyProgress
    }

    private fun postNotification(
        name: String,
        text: String,
        snapshot: PrinterSnapshot,
        event: NotificationEvent,
        bitmap: Bitmap?,
        highPriority: Boolean,
    ) {
        val manager = getSystemService(NotificationManager::class.java)
        val pending = PendingIntent.getActivity(
            this,
            snapshot.printerId.hashCode(),
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val job = snapshot.job?.displayName?.takeIf { it.isNotBlank() }
            ?: snapshot.job?.filename?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        val detail = listOfNotNull(text, job).distinct().joinToString(" · ")
        val alert = highPriority || event == NotificationEvent.ERROR
        val builder = NotificationCompat.Builder(this, if (alert) CHANNEL_ALERTS else CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_zhop)
            .setContentTitle(name)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(if (alert) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(
                when (event) {
                    NotificationEvent.ERROR -> NotificationCompat.CATEGORY_ERROR
                    NotificationEvent.PROGRESS -> NotificationCompat.CATEGORY_PROGRESS
                    NotificationEvent.STATUS -> NotificationCompat.CATEGORY_MESSAGE
                    else -> NotificationCompat.CATEGORY_STATUS
                },
            )
            .setWhen(snapshot.updatedAt)
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (job != null) builder.setSubText(job)
        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(bitmap)
                        .setBigContentTitle(name)
                        .setSummaryText(detail),
                )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        }
        manager.notify(notificationId(snapshot.printerId, event), builder.build())
    }

    private suspend fun cameraBitmap(snapshot: PrinterSnapshot): Bitmap? {
        val camera = snapshot.webcams.firstOrNull()
        val url = snapshot.cameraUrl ?: camera?.snapshotUrl ?: return null
        val bitmap = SnapshotLoader.load(
            url = url,
            maxWidth = 960,
            validateDetail = false,
            useCache = false,
        ) ?: return null
        val rotation = snapshot.cameraRotation.takeIf { it != 0 } ?: camera?.rotation ?: 0
        return rotate(bitmap, rotation)
    }

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return bitmap
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun cancelProgress(printerId: String) {
        getSystemService(NotificationManager::class.java)
            .cancel(notificationId(printerId, NotificationEvent.PROGRESS))
    }

    private fun notificationId(printerId: String, event: NotificationEvent): Int =
        (printerId.hashCode() * 31 + event.ordinal) and 0x7fffffff

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SUMMARY, "Printer monitor", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Ongoing Zhop background monitor"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENTS, "Printer events", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Print started, paused, resumed, finished and progress"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Printer errors", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Print failures and printer warnings"
            },
        )
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        settingsJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private enum class NotificationEvent {
        STARTED, PAUSED, RESUMED, FINISHED, ERROR, STATUS, PROGRESS
    }

    companion object {
        const val CHANNEL_SUMMARY = "zhop_monitor"
        const val CHANNEL_EVENTS = "zhop_events"
        const val CHANNEL_ALERTS = "zhop_alerts"
        const val ACTION_PAUSE = "io.github.hermesgadget.zhop.PAUSE"
        const val ACTION_RESUME = "io.github.hermesgadget.zhop.RESUME"
        const val EXTRA_PRINTER_ID = "printer_id"
        private const val SUMMARY_ID = 1001
        private val ERROR_HINTS = listOf(
            "error", "fail", "fault", "blocked", "jammed", "runout", "thermal",
            "shutdown", "emergency", "stuck", "spaghetti", "abort", "heater",
        )
    }
}
