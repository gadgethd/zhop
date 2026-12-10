package io.github.hermesgadget.zhop

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * Instrumentation smoke tests for the main navigation paths. They run against
 * the debug build, which exposes the local demo driver so the fleet can be
 * populated without a printer on the network.
 */
@RunWith(AndroidJUnit4::class)
class AppNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /**
     * The demo profile persists between test methods. Load it when absent and
     * wait for its first snapshot, so every test starts from a usable fleet.
     */
    private fun ensureDemoFleet() {
        compose.waitUntil(10_000) {
            nodesWithText("Load demo fleet").isNotEmpty() || nodesWithText("Workshop A1 mini").isNotEmpty()
        }
        if (nodesWithText("Load demo fleet").isNotEmpty()) {
            compose.onNodeWithText("Load demo fleet").performClick()
        }
        compose.waitUntil(15_000) { nodesWithText("Workshop A1 mini").isNotEmpty() }
    }

    private fun nodesWithText(text: String) =
        compose.onAllNodesWithText(text).fetchSemanticsNodes()

    private fun cameraNodes() =
        compose.onAllNodesWithContentDescription("Workshop A1 mini camera").fetchSemanticsNodes()

    @Test
    fun demoFleetLoadsAndShowsPrinter() {
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().assertIsDisplayed()
    }

    @Test
    fun printerDetailOpensFromFleet() {
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }
        compose.onNodeWithText("Overview").assertIsDisplayed()
        compose.onNodeWithText("Controls").assertIsDisplayed()
        compose.onNodeWithText("Controls").performClick()
        compose.waitUntil(10_000) { nodesWithText("Motors off").isNotEmpty() }
        compose.onNodeWithText("Motors off").assertExists()
    }

    @Test
    fun cameraStaysVisibleAcrossTabs() {
        ensureDemoFleet()
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().performClick()
        compose.waitUntil(10_000) { nodesWithText("Overview").isNotEmpty() }
        compose.waitUntil(10_000) { cameraNodes().isNotEmpty() }

        compose.onNodeWithText("Controls").performClick()
        compose.waitUntil(10_000) { cameraNodes().isNotEmpty() }

        compose.onNodeWithText("Files").performClick()
        compose.waitUntil(10_000) { cameraNodes().isNotEmpty() }

        compose.onAllNodesWithContentDescription("Workshop A1 mini camera").onFirst().assertExists()
    }

    @Test
    fun addPrinterScreenOpens() {
        compose.onNodeWithContentDescription("Add printer").performClick()
        compose.onNodeWithText("Choose how Zhop should talk to the printer.").assertIsDisplayed()
    }

    @Test
    fun settingsScreenOpens() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Theme").assertIsDisplayed()
        // Wide layouts show one section at a time behind a rail; compact shows all sections.
        if (nodesWithText("Background monitoring").isEmpty()) {
            compose.onAllNodesWithText("Monitoring").onFirst().performClick()
        }
        compose.waitUntil(10_000) { nodesWithText("Background monitoring").isNotEmpty() }
        compose.onNodeWithText("Background monitoring").assertIsDisplayed()
    }

    @Test
    fun settingsSectionSelectionSurvivesRecreate() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(10_000) { nodesWithText("Theme").isNotEmpty() }
        if (compose.onAllNodesWithTag("settings-section-rail").fetchSemanticsNodes().isEmpty()) return
        compose.onNodeWithText("Backup").performClick()
        compose.waitUntil(10_000) { nodesWithText("Export backup").isNotEmpty() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(15_000) { nodesWithText("Export backup").isNotEmpty() }
        compose.onNodeWithText("Export backup").assertIsDisplayed()
    }

    @Test
    fun fleetSurvivesRecreate() {
        ensureDemoFleet()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(15_000) { nodesWithText("Workshop A1 mini").isNotEmpty() }
        compose.onAllNodesWithText("Workshop A1 mini").onFirst().assertIsDisplayed()
    }
}
