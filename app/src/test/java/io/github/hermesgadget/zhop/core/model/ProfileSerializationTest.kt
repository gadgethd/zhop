package io.github.hermesgadget.zhop.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileSerializationTest {
    @Test
    fun removedCardSizeFallsBackToStandard() {
        val oldJson = """
            {"id":"old","name":"Old","driver":"MOONRAKER","baseUrl":"http://192.0.2.10:7125","cardSize":"EXPANDED"}
        """.trimIndent()
        val decoded = ZhopJson.decodeFromString(PrinterProfile.serializer(), oldJson)
        assertEquals(CardSize.STANDARD, decoded.cardSize)
    }

    @Test
    fun profileRoundTripsWithoutSecretFields() {
        val profile = PrinterProfile(
            id = "id",
            name = "Voron",
            driver = DriverType.MOONRAKER,
            baseUrl = "http://192.0.2.10:7125",
            cardSize = CardSize.STANDARD,
        )
        val json = ZhopJson.encodeToString(PrinterProfile.serializer(), profile)
        assertTrue(json.contains("Voron"))
        assertTrue(!json.contains("apiKey", ignoreCase = true))
        val decoded = ZhopJson.decodeFromString(PrinterProfile.serializer(), json)
        assertEquals(profile, decoded)
    }
}
