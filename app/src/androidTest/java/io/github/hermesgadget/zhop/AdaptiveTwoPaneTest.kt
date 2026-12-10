package io.github.hermesgadget.zhop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import io.github.hermesgadget.zhop.core.ui.WindowLayout
import io.github.hermesgadget.zhop.ui.components.AdaptiveTwoPane
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdaptiveTwoPaneTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun singleModeShowsOnlySingleContent() {
        compose.setContent {
            AdaptiveTwoPane(
                layout = WindowLayout(widthDp = 411, heightDp = 891),
                first = { Text("first") },
                second = { Text("second") },
                single = { Text("single") },
            )
        }
        compose.onNodeWithText("single").assertIsDisplayed()
        compose.onNodeWithText("first").assertDoesNotExist()
        compose.onNodeWithText("second").assertDoesNotExist()
    }

    @Test
    fun sideBySideShowsBothPanesWithoutOverlap() {
        compose.setContent {
            AdaptiveTwoPane(
                layout = WindowLayout(widthDp = 1000, heightDp = 800),
                first = { Box(Modifier.fillMaxSize()) { Text("first") } },
                second = { Box(Modifier.fillMaxSize()) { Text("second") } },
            )
        }
        compose.onNodeWithText("first").assertIsDisplayed()
        compose.onNodeWithText("second").assertIsDisplayed()
        val first = compose.onNodeWithTag("pane-first").getBoundsInRoot()
        val second = compose.onNodeWithTag("pane-second").getBoundsInRoot()
        assertTrue(first.right.value <= second.left.value)
    }

    @Test
    fun sideBySideUsesRealHingeWidth() {
        compose.setContent {
            AdaptiveTwoPane(
                layout = WindowLayout(
                    widthDp = 674,
                    heightDp = 841,
                    verticalHingeStartDp = 330,
                    verticalHingeWidthDp = 14,
                ),
                first = { Box(Modifier.fillMaxSize()) { Text("first") } },
                second = { Box(Modifier.fillMaxSize()) { Text("second") } },
            )
        }
        val first = compose.onNodeWithTag("pane-first").getBoundsInRoot()
        val second = compose.onNodeWithTag("pane-second").getBoundsInRoot()
        assertTrue(first.right.value <= 331f)
        assertTrue(second.left.value >= 343f)
    }

    @Test
    fun tabletopStacksPanesVertically() {
        compose.setContent {
            AdaptiveTwoPane(
                layout = WindowLayout(
                    widthDp = 674,
                    heightDp = 841,
                    isTabletop = true,
                    horizontalHingeStartDp = 380,
                    horizontalHingeHeightDp = 20,
                ),
                first = { Box(Modifier.fillMaxSize()) { Text("first") } },
                second = { Box(Modifier.fillMaxSize()) { Text("second") } },
            )
        }
        compose.onNodeWithText("first").assertIsDisplayed()
        compose.onNodeWithText("second").assertIsDisplayed()
        val first = compose.onNodeWithTag("pane-first").getBoundsInRoot()
        val second = compose.onNodeWithTag("pane-second").getBoundsInRoot()
        assertTrue(first.bottom.value <= second.top.value)
    }
}
