package io.github.hermesgadget.zhop.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowLayoutTest {

    @Test
    fun phoneIsSinglePane() {
        assertEquals(PaneMode.SINGLE, WindowLayout(widthDp = 411, heightDp = 891).paneMode)
    }

    @Test
    fun unfoldedFoldableIsTwoPane() {
        assertEquals(PaneMode.SIDE_BY_SIDE, WindowLayout(widthDp = 674, heightDp = 841).paneMode)
    }

    @Test
    fun tabletIsTwoPane() {
        assertEquals(PaneMode.SIDE_BY_SIDE, WindowLayout(widthDp = 1280, heightDp = 800).paneMode)
    }

    @Test
    fun tabletopStacksAtAnyWidth() {
        assertEquals(
            PaneMode.STACKED,
            WindowLayout(widthDp = 674, heightDp = 841, isTabletop = true).paneMode,
        )
    }

    @Test
    fun widthJustBelowThresholdStaysSingle() {
        assertEquals(PaneMode.SINGLE, WindowLayout(widthDp = 599, heightDp = 900).paneMode)
    }

    @Test
    fun widthAtThresholdBecomesTwoPane() {
        assertEquals(PaneMode.SIDE_BY_SIDE, WindowLayout(widthDp = 600, heightDp = 900).paneMode)
    }
}
