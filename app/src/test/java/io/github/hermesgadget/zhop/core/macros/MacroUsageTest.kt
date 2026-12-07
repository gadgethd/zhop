package io.github.hermesgadget.zhop.core.macros

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.github.hermesgadget.zhop.core.data.SettingsStore
import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MacroPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MacroUsageTest {
    @get:Rule val folder = TemporaryFolder()

    private val park = Macro("PARK", group = "Prepare")
    private val home = Macro("HOME", group = "Prepare")
    private val mesh = Macro("BED_MESH", group = "Calibration")
    private val macros = listOf(park, home, mesh)

    @Test fun recentRunsAreNewestFirstWithoutDuplicatesAndCapped() {
        var preferences = MacroPreferences()
        preferences = MacroUsage.recordRun(preferences, "PARK")
        preferences = MacroUsage.recordRun(preferences, "HOME")
        preferences = MacroUsage.recordRun(preferences, "BED_MESH")
        preferences = MacroUsage.recordRun(preferences, "PARK")
        assertEquals(listOf("PARK", "BED_MESH", "HOME"), preferences.recent)

        preferences = MacroUsage.recordRun(preferences, "HOME", limit = 2)
        assertEquals(listOf("HOME", "PARK"), preferences.recent)

        assertEquals(preferences, MacroUsage.recordRun(preferences, "  "))
    }

    @Test fun recentShortcutsKeepStoredOrderAndDropStaleNames() {
        val preferences = MacroPreferences(recent = listOf("BED_MESH", "REMOVED", "PARK", "PARK"))
        assertEquals(listOf(mesh, park), MacroUsage.recentMacros(macros, preferences))
        assertEquals(listOf(mesh), MacroUsage.recentMacros(macros, preferences, limit = 1))
        assertTrue(MacroUsage.recentMacros(macros, MacroPreferences()).isEmpty())
    }

    @Test fun favouriteTogglePinsToFrontAndReleasesOnSecondTap() {
        var preferences = MacroPreferences()
        preferences = MacroUsage.toggleFavourite(preferences, "PARK")
        assertEquals(listOf("PARK"), preferences.favourites)
        assertEquals(listOf("PARK"), preferences.order)
        assertTrue(MacroUsage.isFavourite(preferences, "PARK"))

        preferences = MacroUsage.toggleFavourite(preferences, "BED_MESH")
        assertEquals(listOf("PARK", "BED_MESH"), preferences.favourites)
        assertEquals(listOf("BED_MESH", "PARK"), preferences.order)

        preferences = MacroUsage.toggleFavourite(preferences, "PARK")
        assertEquals(listOf("BED_MESH"), preferences.favourites)
        assertEquals(listOf("BED_MESH"), preferences.order)
        assertFalse(MacroUsage.isFavourite(preferences, "PARK"))
    }

    @Test fun groupingIsPreservedAndOnlyOrderChangesInsideEachGroup() {
        val preferences = MacroPreferences(
            favourites = listOf("BED_MESH", "HOME"),
            order = listOf("BED_MESH", "HOME"),
        )
        val groups = MacroUsage.groupedForDisplay(macros, preferences)

        // Same two sections, in first-appearance order, with the same members as the old groupBy.
        assertEquals(listOf("Prepare", "Calibration"), groups.map { it.name })
        assertEquals(setOf(park, home), groups[0].macros.toSet())
        assertEquals(setOf(mesh), groups[1].macros.toSet())
        assertEquals(listOf("HOME", "PARK"), groups[0].macros.map { it.name })
        assertEquals(listOf("BED_MESH"), groups[1].macros.map { it.name })

        val baseline = MacroUsage.groupedForDisplay(macros, MacroPreferences())
        assertEquals(groups.map { it.name }, baseline.map { it.name })
        assertEquals(groups.map { it.macros.toSet() }, baseline.map { it.macros.toSet() })
    }

    @Test fun savedOrderIsHonouredWithoutFavourites() {
        val preferences = MacroPreferences(order = listOf("HOME", "PARK"))
        val ordered = MacroUsage.orderWithinGroup(listOf(park, home), preferences)
        assertEquals(listOf("HOME", "PARK"), ordered.map { it.name })
    }

    @Test fun blankGroupFallsBackToDefaultAndNoPreferencesKeepsDriverOrder() {
        val default = Macro("START", group = "")
        val groups = MacroUsage.groupedForDisplay(listOf(default, park), MacroPreferences())
        assertEquals(listOf("Default", "Prepare"), groups.map { it.name })
        assertEquals(listOf(default, park), groups.flatMap { it.macros })
        assertEquals(macros, MacroUsage.orderWithinGroup(macros, MacroPreferences()))
    }

    @Test fun preferencesPersistPerPrinterThroughStoreReopen() = runBlocking {
        val p1 = MacroPreferences(favourites = listOf("PARK"), recent = listOf("PARK", "HOME"), order = listOf("PARK"))
        val p2 = MacroPreferences(recent = listOf("BED_MESH"))
        withStore { data ->
            SettingsStore(data).apply {
                setMacroPreferences("p1", p1)
                setMacroPreferences("p2", p2)
            }
        }
        withStore { data ->
            val stored = SettingsStore(data).settings.first().macroPreferences
            assertEquals(mapOf("p1" to p1, "p2" to p2), stored)
        }
    }

    private suspend fun <T> withStore(block: suspend (DataStore<Preferences>) -> T): T {
        val job = SupervisorJob()
        val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            folder.root.resolve("zhop_settings.preferences_pb")
        }
        return try {
            block(data)
        } finally {
            job.cancelAndJoin()
        }
    }
}
