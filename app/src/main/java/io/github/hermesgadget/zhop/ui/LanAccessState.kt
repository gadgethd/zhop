package io.github.hermesgadget.zhop.ui

internal const val LAN_PERMISSION_API = 37

internal enum class LanAccessState { ALLOWED, REQUEST, RETRY, SETTINGS }

internal fun lanAccessState(sdk: Int, granted: Boolean, requestedBefore: Boolean, showRationale: Boolean): LanAccessState =
    when {
        sdk < LAN_PERMISSION_API || granted -> LanAccessState.ALLOWED
        showRationale -> LanAccessState.RETRY
        !requestedBefore -> LanAccessState.REQUEST
        else -> LanAccessState.SETTINGS
    }

internal fun shouldMonitor(enabled: Boolean, access: LanAccessState): Boolean =
    enabled && access == LanAccessState.ALLOWED
