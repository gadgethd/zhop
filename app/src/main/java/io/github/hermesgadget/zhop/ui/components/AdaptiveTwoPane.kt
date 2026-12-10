package io.github.hermesgadget.zhop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.core.ui.PaneMode
import io.github.hermesgadget.zhop.core.ui.WindowLayout

/**
 * Two-pane container that follows the window posture instead of assuming a
 * centred fold: it places the second pane after the real hinge start + width,
 * or below the real horizontal hinge, so content never sits under the hinge.
 */
@Composable
fun AdaptiveTwoPane(
    layout: WindowLayout,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    single: @Composable () -> Unit = first,
    firstPaneWidth: Dp = 360.dp,
    modifier: Modifier = Modifier,
) {
    when (layout.paneMode) {
        PaneMode.SINGLE -> Box(modifier.fillMaxSize()) { single() }
        PaneMode.SIDE_BY_SIDE -> HorizontalPanes(layout, first, second, firstPaneWidth, modifier)
        PaneMode.STACKED -> VerticalPanes(layout, first, second, modifier)
    }
}

@Composable
private fun HorizontalPanes(
    layout: WindowLayout,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    firstPaneWidth: Dp,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    Layout(
        modifier = modifier,
        content = {
            Box(Modifier.testTag("pane-first")) { first() }
            Box(Modifier.testTag("pane-second")) { second() }
        },
    ) { measurables, constraints ->
        val totalWidth = constraints.maxWidth
        val hasHinge = layout.verticalHingeWidthDp > 0
        val firstWidthPx = if (hasHinge) {
            with(density) { layout.verticalHingeStartDp.dp.roundToPx() }
        } else {
            val fraction = if (totalWidth < with(density) { 840.dp.roundToPx() }) 0.45f else 0.38f
            minOf(with(density) { firstPaneWidth.roundToPx() }, (totalWidth * fraction).toInt())
        }
        val gapPx = if (hasHinge) {
            with(density) { layout.verticalHingeWidthDp.dp.roundToPx() }
        } else {
            with(density) { 24.dp.roundToPx() }
        }
        val secondWidthPx = (totalWidth - firstWidthPx - gapPx).coerceAtLeast(0)
        val firstPlaceable = measurables[0].measure(Constraints.fixed(firstWidthPx, constraints.maxHeight))
        val secondPlaceable = measurables[1].measure(Constraints.fixed(secondWidthPx, constraints.maxHeight))
        layout(totalWidth, constraints.maxHeight) {
            firstPlaceable.place(0, 0)
            secondPlaceable.place(firstWidthPx + gapPx, 0)
        }
    }
}

@Composable
private fun VerticalPanes(
    layout: WindowLayout,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    Layout(
        modifier = modifier,
        content = {
            Box(Modifier.testTag("pane-first")) { first() }
            Box(Modifier.testTag("pane-second")) { second() }
        },
    ) { measurables, constraints ->
        val totalHeight = constraints.maxHeight
        val hasHinge = layout.horizontalHingeHeightDp > 0
        val firstHeightPx = if (hasHinge) {
            with(density) { layout.horizontalHingeStartDp.dp.roundToPx() }
        } else {
            (totalHeight * 0.45f).toInt()
        }
        val gapPx = if (hasHinge) {
            with(density) { layout.horizontalHingeHeightDp.dp.roundToPx() }
        } else {
            with(density) { 24.dp.roundToPx() }
        }
        val secondHeightPx = (totalHeight - firstHeightPx - gapPx).coerceAtLeast(0)
        val firstPlaceable = measurables[0].measure(Constraints.fixed(constraints.maxWidth, firstHeightPx))
        val secondPlaceable = measurables[1].measure(Constraints.fixed(constraints.maxWidth, secondHeightPx))
        layout(constraints.maxWidth, totalHeight) {
            firstPlaceable.place(0, 0)
            secondPlaceable.place(0, firstHeightPx + gapPx)
        }
    }
}
