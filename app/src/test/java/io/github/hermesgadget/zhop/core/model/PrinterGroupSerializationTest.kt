package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PrinterGroupSerializationTest {
    @Test
    fun groupsRoundTripThroughSettingsJson() {
        val groups = listOf(
            PrinterGroup(id = "group-1", name = "Klipper", printerIds = setOf("voron", "sv08")),
            PrinterGroup(id = "group-2", name = "Bambu"),
        )
        val encoded = Json.encodeToString(groups)
        assertEquals(groups, Json.decodeFromString<List<PrinterGroup>>(encoded))
    }
}
