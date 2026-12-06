package io.github.hermesgadget.zhop.ui

import io.github.hermesgadget.zhop.core.model.*
import io.github.hermesgadget.zhop.ui.addprinter.PrinterPairing
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class PrinterPairingTest {
    @Test fun `stale success cannot authorize an edited address`() = runTest {
        lateinit var pending: Continuation<ProbeResult>
        val pairing = PrinterPairing(this, { _, _ -> suspendCoroutine { pending = it } }, { _, _ -> error("must not save") }, { "id" }, { 0 })
        pairing.setUrl("http://a.local"); pairing.test(); runCurrent()
        pairing.setUrl("http://b.local")
        pending.resume(ProbeResult(true)); runCurrent()
        pairing.save(); runCurrent()
        assertNull(pairing.state.value.probe)
        assertFalse(pairing.state.value.canSave)
    }

    @Test fun `driver and key changes invalidate discovery and a stale failure cannot replace a newer success`() = runTest {
        val pending = mutableListOf<Continuation<ProbeResult>>()
        val pairing = PrinterPairing(this, { _, _ -> suspendCoroutine { pending += it } }, { _, _ -> true }, { "id" }, { 0 })
        pairing.setUrl("http://a.local"); pairing.test(); runCurrent()
        pairing.setDriver(DriverType.BAMBUDDY); pairing.test(); runCurrent()
        val discovered = DiscoveredPrinter("buddy", "Buddy")
        pending[1].resume(ProbeResult(true, discoveredPrinters = listOf(discovered))); runCurrent()
        pending[0].resume(ProbeResult(false, message = "stale")); runCurrent()
        assertEquals(setOf("buddy"), pairing.state.value.selected)
        assertNull(pairing.state.value.error)
        pairing.setApiKey("new key")
        assertTrue(pairing.state.value.discovered.isEmpty())
        assertTrue(pairing.state.value.selected.isEmpty())
        assertFalse(pairing.state.value.canSave)
    }

    @Test fun `a serial edit invalidates the successful Bambu LAN probe`() = runTest {
        val pairing = PrinterPairing(this, { _, _ -> ProbeResult(true) }, { _, _ -> error("must not save") }, { "id" }, { 0 })
        pairing.setDriver(DriverType.BAMBU_LAN)
        pairing.setUrl("a.local"); pairing.setSerial("serial-a"); pairing.setApiKey("lan-code")
        pairing.test(); runCurrent()
        assertTrue(pairing.state.value.canSave)
        pairing.setSerial("serial-b")
        pairing.save(); runCurrent()
        assertFalse(pairing.state.value.canSave)
    }

    @Test fun `discovery saves only selected printers with their own connection options`() = runTest {
        val discovered = listOf("one", "two", "three").mapIndexed { index, id ->
            DiscoveredPrinter(id, id, driverOptions = buildJsonObject { put("printerId", index + 1) })
        }
        val saves = mutableListOf<Pair<List<PrinterProfile>, String?>>()
        var nextId = 0
        val pairing = PrinterPairing(
            this, { _, _ -> ProbeResult(true, discoveredPrinters = discovered) },
            { profiles, key -> saves += profiles to key; true }, { "id-${nextId++}" }, { 12 },
        )
        pairing.setDriver(DriverType.BAMBUDDY)
        pairing.setUrl("http://fixture.invalid")
        pairing.setApiKey("fixture-key")
        pairing.test()
        runCurrent()
        discovered.forEach { pairing.toggleSelected(it.externalId) }
        pairing.toggleSelected("not-discovered")
        pairing.save()
        runCurrent()
        assertFalse(pairing.state.value.canSave)
        assertTrue(saves.isEmpty())

        pairing.toggleSelected("two")
        pairing.toggleSelected("three")
        pairing.save()
        runCurrent()
        val (profiles, key) = saves.single()
        assertEquals(listOf("two", "three"), profiles.map { it.name })
        assertEquals(discovered.drop(1).map { it.driverOptions }, profiles.map { it.driverOptions })
        assertEquals(listOf(12, 13), profiles.map { it.sortOrder })
        assertEquals("fixture-key", key)
    }

    @Test fun `failed secure save keeps verified input available for a retry`() = runTest {
        val saves = mutableListOf<Pair<String, String?>>()
        val pairing = PrinterPairing(this, { _, _ -> ProbeResult(true) }, { profiles, key ->
            saves += profiles.single().baseUrl to key
            saves.size == 2
        }, { "id" }, { 0 })
        pairing.setUrl("http://fixture.invalid")
        pairing.setApiKey("fixture-key")
        pairing.test()
        runCurrent()
        pairing.save()
        runCurrent()
        assertTrue(pairing.state.value.canSave)
        assertNotNull(pairing.state.value.error)
        assertFalse(pairing.state.value.saved)

        pairing.save()
        runCurrent()
        assertEquals(List(2) { "http://fixture.invalid" to "fixture-key" }, saves)
        assertTrue(pairing.state.value.saved)
        assertNull(pairing.state.value.error)
        assertEquals("", pairing.state.value.apiKey)
    }

    @Test fun `name editing preserves verification and save uses a single snapshot`() = runTest {
        val saves = mutableListOf<Pair<PrinterProfile, String?>>()
        val pairing = PrinterPairing(this, { _, _ -> ProbeResult(true) }, { profiles, key -> saves += profiles.single() to key; true }, { "id" }, { 0 })
        pairing.setUrl("http://a.local"); pairing.setApiKey("a-key"); pairing.test(); runCurrent()
        pairing.setName("Renamed")
        assertTrue(pairing.state.value.canSave)
        pairing.save()
        pairing.setUrl("http://b.local"); pairing.setApiKey("b-key"); pairing.setName("Other")
        pairing.save(); runCurrent()
        assertEquals(1, saves.size)
        assertEquals("Renamed", saves.single().first.name)
        assertEquals("http://a.local", saves.single().first.baseUrl)
        assertEquals("a-key", saves.single().second)
    }
}
