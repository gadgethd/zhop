package io.github.hermesgadget.zhop.widget

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState

// Use successful contact, not the cache write or the last change visible to the app.
internal const val CONTACT_MAX_AGE_MS = 5 * 60_000L

internal fun List<PrinterProfile>.widgetEligible() = filter { it.visible }.sortedBy { it.sortOrder }

internal sealed interface PrinterBinding {
    data object Choose : PrinterBinding
    data object Waiting : PrinterBinding
    data object Unavailable : PrinterBinding
    data class Bound(val printer: WidgetPrinter) : PrinterBinding
}

enum class WidgetStatus(val label: String, val shortLabel: String = label) {
    PRINTING("Printing"),
    PREPARING("Preparing", "Prep"),
    PAUSED("Paused"),
    FINISHED("Finished", "Done"),
    FAILED("Print failed", "Failed"),
    IDLE("Idle"),
    OFFLINE("Offline"),
    CONNECTING("Connecting"),
    AUTH_ERROR("Sign-in failed", "Auth error"),
    PERMISSION_DENIED("Allow local network", "No access"),
    STALE("Stale data", "Stale"),
    UNKNOWN("Status unknown", "Unknown");

    internal val activePriority: Int?
        get() = when (this) {
            PRINTING -> 0
            PREPARING -> 1
            PAUSED -> 2
            else -> null
        }

    internal val isActive: Boolean get() = activePriority != null

    internal val isQuiet: Boolean get() = this == IDLE || this == FINISHED
}

internal data class WidgetPresentation(val printers: List<WidgetPrinter>) {
    fun binding(selectedId: String?, profiles: List<PrinterProfile>?): PrinterBinding {
        if (selectedId == null) return PrinterBinding.Choose
        if (profiles != null && profiles.none { it.visible && it.id == selectedId }) {
            return PrinterBinding.Unavailable
        }
        return printers.firstOrNull { it.id == selectedId }?.let { PrinterBinding.Bound(it) }
            ?: PrinterBinding.Waiting
    }

    val activePrinters: List<WidgetPrinter>
        get() = printers.filter { it.displayStatus.isActive }
            .sortedBy { it.displayStatus.activePriority }.distinctBy { it.id }

    val idleCount: Int get() = printers.count { it.displayStatus.isQuiet }
    val printingCount: Int get() = printers.count {
        it.displayStatus == WidgetStatus.PRINTING || it.displayStatus == WidgetStatus.PREPARING
    }

    private val statuses get() = printers.map { it.displayStatus }
    private val allQuiet get() = printers.isNotEmpty() && idleCount == printers.size

    val headline: String get() = when {
        printers.isEmpty() -> "Add a printer"
        WidgetStatus.PERMISSION_DENIED in statuses -> "Allow local network"
        WidgetStatus.FAILED in statuses || WidgetStatus.AUTH_ERROR in statuses -> "Printers need attention"
        WidgetStatus.STALE in statuses -> "Stale printer data"
        statuses.all { it == WidgetStatus.OFFLINE } -> if (printers.size == 1) "Printer offline" else "Printers offline"
        WidgetStatus.CONNECTING in statuses -> "Connecting to printers"
        allQuiet -> "All quiet"
        else -> "Printer status unknown"
    }

    val noActiveHeadline: String get() = if (allQuiet) "Nothing printing" else headline

    val summary: String get() = buildList {
        val counts = statuses.groupingBy { it }.eachCount()
        listOf(
            WidgetStatus.PERMISSION_DENIED to "no access",
            WidgetStatus.AUTH_ERROR to "sign-in failed",
            WidgetStatus.FAILED to "failed",
            WidgetStatus.STALE to "stale",
            WidgetStatus.OFFLINE to "offline",
            WidgetStatus.CONNECTING to "connecting",
            WidgetStatus.UNKNOWN to "unknown",
            WidgetStatus.PRINTING to "printing",
            WidgetStatus.PREPARING to "preparing",
            WidgetStatus.PAUSED to "paused",
        ).forEach { (status, label) ->
            counts[status]?.let { add("$it $label") }
        }
        if (idleCount > 0) add("$idleCount idle")
    }.joinToString(" · ")

    val tile: WidgetTileStatus get() {
        val active = activePrinters.firstOrNull()
        return when {
            printers.isEmpty() -> WidgetTileStatus(false, "Set up", "No printer data. Open Zhop to set up.")
            active != null -> {
                val subtitle = listOfNotNull(active.name, active.displayStatus.label, active.progress?.let { "$it%" })
                    .joinToString(" · ")
                WidgetTileStatus(true, subtitle, if (printers.size == 1) subtitle else "$subtitle. $summary")
            }
            allQuiet -> WidgetTileStatus(false, summary, "All printers idle")
            else -> WidgetTileStatus(false, headline, summary)
        }
    }
}

internal data class WidgetTileStatus(val active: Boolean, val subtitle: String, val description: String)

internal fun WidgetState.presentation(now: Long, localNetworkAllowed: Boolean = true): WidgetPresentation =
    WidgetPresentation(printers.map { printer ->
        val status = when {
            !localNetworkAllowed -> WidgetStatus.PERMISSION_DENIED
            else -> when (printer.connection) {
                ConnectionStatus.CONNECTING.name -> WidgetStatus.CONNECTING
                ConnectionStatus.AUTH_ERROR.name -> WidgetStatus.AUTH_ERROR
                ConnectionStatus.OFFLINE.name -> WidgetStatus.OFFLINE
                ConnectionStatus.ONLINE.name -> when {
                    printer.printerState == PrinterState.UNKNOWN -> WidgetStatus.UNKNOWN
                    printer.printerState == PrinterState.OFFLINE -> WidgetStatus.OFFLINE
                    printer.lastSeenAt?.let { it > 0 && now - it in 0 until CONTACT_MAX_AGE_MS } != true ->
                        WidgetStatus.STALE
                    else -> printer.printerState.toWidgetStatus()
                }
                else -> WidgetStatus.UNKNOWN
            }
        }
        if (status.isActive || status.isQuiet || status == WidgetStatus.FAILED) {
            printer.copy(displayStatus = status, progress = printer.progress.takeIf { status.isActive })
        } else {
            // Keep the last job state and contact for explicitly last-known text, not live metrics.
            WidgetPrinter(
                id = printer.id,
                name = printer.name,
                state = printer.state,
                connection = printer.connection,
                lastSeenAt = printer.lastSeenAt,
                displayStatus = status,
            )
        }
    })

internal fun PrinterState.toWidgetStatus(): WidgetStatus = when (this) {
    PrinterState.PRINTING -> WidgetStatus.PRINTING
    PrinterState.PREPARING -> WidgetStatus.PREPARING
    PrinterState.PAUSED -> WidgetStatus.PAUSED
    PrinterState.FINISHED -> WidgetStatus.FINISHED
    PrinterState.FAILED -> WidgetStatus.FAILED
    PrinterState.IDLE -> WidgetStatus.IDLE
    PrinterState.OFFLINE -> WidgetStatus.OFFLINE
    PrinterState.UNKNOWN -> WidgetStatus.UNKNOWN
}
