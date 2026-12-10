package io.github.hermesgadget.zhop

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.accessibility.AccessibilityChecks
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Runs Espresso's accessibility checks while navigating the main flows.
 * Checks cover touch targets, missing labels and contrast on the Android view tree.
 */
class AccessibilityTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun enableAccessibilityChecks() {
        AccessibilityChecks.enable().setRunChecksFromRootView(true)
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
    fun fleetAndPrinterDetailPassAccessibilityChecks() {
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }
    }

    @Test
    fun settingsPassesAccessibilityChecks() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(10_000) { nodesWithText("Appearance").isNotEmpty() }
    }
}
