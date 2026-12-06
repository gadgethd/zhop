package io.github.hermesgadget.zhop.core.macros

import io.github.hermesgadget.zhop.core.model.Macro
import io.github.hermesgadget.zhop.core.model.MacroPreferences

data class MacroGroup(val name: String, val macros: List<Macro>)

/**
 * Per-printer macro usage rules. The sheet keeps its existing `Macro.group` sections; these
 * helpers only decide the order inside a section and the shortcut list above it.
 */
object MacroUsage {
    const val RECENT_LIMIT = 8
    const val RECENT_SHORTCUTS = 6

    /** Newest first, no duplicates, capped so the preference cannot grow without bound. */
    fun recordRun(
        preferences: MacroPreferences,
        macroName: String,
        limit: Int = RECENT_LIMIT,
    ): MacroPreferences {
        if (macroName.isBlank() || limit <= 0) return preferences
        val recent = (listOf(macroName) + preferences.recent.filterNot { it == macroName }).take(limit)
        return preferences.copy(recent = recent)
    }

    /**
     * Favouriting pins a macro to the front of its group and records it in the user order.
     * Unfavouriting releases the pin so the macro returns to its printer-provided position.
     */
    fun toggleFavourite(preferences: MacroPreferences, macroName: String): MacroPreferences {
        if (macroName.isBlank()) return preferences
        val wasFavourite = macroName in preferences.favourites
        val favourites = if (wasFavourite) {
            preferences.favourites.filterNot { it == macroName }
        } else {
            preferences.favourites + macroName
        }
        val order = if (wasFavourite) {
            preferences.order.filterNot { it == macroName }
        } else {
            listOf(macroName) + preferences.order.filterNot { it == macroName }
        }
        return preferences.copy(favourites = favourites, order = order)
    }

    fun isFavourite(preferences: MacroPreferences, macroName: String): Boolean =
        macroName in preferences.favourites

    /** Resolves stored names against the current macro list, dropping stale entries. */
    fun recentMacros(
        macros: List<Macro>,
        preferences: MacroPreferences,
        limit: Int = RECENT_SHORTCUTS,
    ): List<Macro> {
        if (limit <= 0) return emptyList()
        val byName = macros.associateBy { it.name }
        val seen = mutableSetOf<String>()
        return preferences.recent.asSequence()
            .mapNotNull { byName[it] }
            .filter { seen.add(it.name) }
            .take(limit)
            .toList()
    }

    /**
     * Same `groupBy` the sheet has always used: blank group becomes Default and group order is
     * first appearance. Favourites sort first inside their own group, then the saved order.
     */
    fun groupedForDisplay(macros: List<Macro>, preferences: MacroPreferences): List<MacroGroup> =
        macros.groupBy { it.group.ifBlank { "Default" } }
            .map { (name, groupMacros) -> MacroGroup(name, orderWithinGroup(groupMacros, preferences)) }

    fun orderWithinGroup(macros: List<Macro>, preferences: MacroPreferences): List<Macro> {
        if (preferences.favourites.isEmpty() && preferences.order.isEmpty()) return macros
        val orderIndex = preferences.order.withIndex().associate { (index, name) -> name to index }
        return macros.sortedWith(
            compareBy<Macro> { if (it.name in preferences.favourites) 0 else 1 }
                .thenBy { orderIndex[it.name] ?: Int.MAX_VALUE },
        )
    }
}
