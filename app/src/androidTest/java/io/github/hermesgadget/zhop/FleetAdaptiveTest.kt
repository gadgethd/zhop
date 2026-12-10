package io.github.hermesgadget.zhop

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assume
import org.junit.Rule
import org.junit.Test

class FleetAdaptiveTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun requireWideLayout() {
        var widthDp = 0
        compose.activityRule.scenario.onActivity { widthDp = it.resources.configuration.screenWidthDp }
        Assume.assumeTrue("wide-screen layout only", widthDp >= 600)
    }

    private fun nodesWithText(text: String) =
        compose.onAllNodesWithText(text).fetchSemanticsNodes()

    private fun ensureDemoFleet() {
        compose.waitUntil(20_000) {
            nodesWithText("Load demo fleet").isNotEmpty() ||
                nodesWithText("Workshop A1 mini").isNotEmpty()
        }
        if (nodesWithText("Workshop A1 mini").isEmpty()) {
            compose.onNodeWithText("Load demo fleet").performClick()
        }
        compose.waitUntil(20_000) { nodesWithText("Workshop A1 mini").isNotEmpty() }
    }

    @Test
    fun wideTapShowsListAndDetailTogether() {
        requireWideLayout()
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }
        // The fleet pane keeps its top bar while the detail pane is open.
        compose.onNodeWithText("Zhop").assertExists()
        compose.onNodeWithText("Overview").assertExists()
    }

    @Test
    fun backClearsSelectionBeforeLeavingTheScreen() {
        requireWideLayout()
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }

        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        compose.waitUntil(10_000) { nodesWithText("Select a printer").isNotEmpty() }
        compose.onNodeWithText("Select a printer").assertExists()
    }

    @Test
    fun selectionSurvivesRecreate() {
        requireWideLayout()
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }

        compose.activityRule.scenario.recreate()

        compose.waitUntil(15_000) { nodesWithText("Overview").isNotEmpty() }
        compose.onNodeWithText("Overview").assertExists()
    }
}
