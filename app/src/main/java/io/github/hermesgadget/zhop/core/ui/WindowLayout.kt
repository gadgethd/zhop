package io.github.hermesgadget.zhop.core.ui

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.separatingHorizontalHingeBounds
import androidx.compose.material3.adaptive.separatingVerticalHingeBounds
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

enum class PaneMode { SINGLE, SIDE_BY_SIDE, STACKED }

/**
 * Window geometry Zhop cares about. Widths are in dp so the classification is
 * independent of display density and survives multi-window resizing.
 */
data class WindowLayout(
    val widthDp: Int,
    val heightDp: Int,
    val isTabletop: Boolean = false,
    val verticalHingeStartDp: Int = 0,
    val verticalHingeWidthDp: Int = 0,
    val horizontalHingeStartDp: Int = 0,
    val horizontalHingeHeightDp: Int = 0,
) {
    val paneMode: PaneMode
        get() = when {
            isTabletop -> PaneMode.STACKED
            widthDp >= TWO_PANE_MIN_WIDTH_DP -> PaneMode.SIDE_BY_SIDE
            else -> PaneMode.SINGLE
        }

    companion object {
        const val TWO_PANE_MIN_WIDTH_DP = 600
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun rememberWindowLayout(): WindowLayout {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val posture = adaptiveInfo.windowPosture
    val density = LocalDensity.current
    val containerSize = LocalWindowInfo.current.containerSize
    val configuration = LocalConfiguration.current

    val widthPx = containerSize.width.takeIf { it > 0 } ?: configuration.screenWidthDp
    val heightPx = containerSize.height.takeIf { it > 0 } ?: configuration.screenHeightDp
    val isContainerPixels = containerSize.width > 0

    val widthDp = if (isContainerPixels) with(density) { widthPx.toDp().value.toInt() } else widthPx
    val heightDp = if (isContainerPixels) with(density) { heightPx.toDp().value.toInt() } else heightPx

    val vertical = posture.separatingVerticalHingeBounds.firstOrNull()
    val horizontal = posture.separatingHorizontalHingeBounds.firstOrNull()

    return WindowLayout(
        widthDp = widthDp,
        heightDp = heightDp,
        isTabletop = posture.isTabletop,
        verticalHingeStartDp = vertical?.let { with(density) { it.left.toDp().value.toInt() } } ?: 0,
        verticalHingeWidthDp = vertical?.let { with(density) { it.width.toDp().value.toInt() } } ?: 0,
        horizontalHingeStartDp = horizontal?.let { with(density) { it.top.toDp().value.toInt() } } ?: 0,
        horizontalHingeHeightDp = horizontal?.let { with(density) { it.height.toDp().value.toInt() } } ?: 0,
    )
}
