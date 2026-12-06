package io.github.hermesgadget.zhop.ui

import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.ui.printer.FolderBrowser
import io.github.hermesgadget.zhop.ui.printer.FolderContents
import io.github.hermesgadget.zhop.ui.printer.UploadDestination
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class FolderBrowserTest {
    private val a = PrinterFolder("a", "A", path = "A")
    private val b = PrinterFolder("b", "B", parentId = "a", path = "A/B")
    private val fileA = PrintFile("same.gcode", "same.gcode", path = "A/same.gcode")
    private val fileB = fileA.copy(path = "A/B/same.gcode")

    @Test fun `up supersedes delayed child load and invalidates old row actions`() = runTest {
        val reads = mutableListOf<Pair<PrinterFolder?, Continuation<FolderContents>>>()
        val browser = FolderBrowser("printer", this) { _, folder ->
            suspendCoroutine { reads += folder to it }
        }
        browser.refresh(); runCurrent()
        reads[0].second.resume(FolderContents(emptyList(), listOf(a))); runCurrent()
        browser.open(browser.state.value.requestId, a); runCurrent()
        reads[1].second.resume(FolderContents(listOf(fileA), listOf(b))); runCurrent()
        val inA = browser.state.value
        browser.open(inA.requestId, b); runCurrent()
        assertEquals(listOf(a, b), browser.state.value.trail)
        assertTrue(browser.state.value.loading)
        assertTrue(browser.state.value.files.isEmpty())
        assertNull(browser.authorize(inA.requestId, listOf(fileA)))
        browser.up(); runCurrent()
        assertEquals(listOf(null, a, b, a), reads.map { it.first })
        reads[3].second.resume(FolderContents(listOf(fileA), listOf(b))); runCurrent()
        reads[2].second.resume(FolderContents(listOf(fileB), emptyList())); runCurrent()
        assertEquals(listOf(a), browser.state.value.trail)
        assertEquals(listOf(fileA), browser.state.value.files)
        assertNull(browser.authorize(browser.state.value.requestId, listOf(fileB)))
        assertNotNull(browser.authorize(browser.state.value.requestId, listOf(fileA)))
    }

    @Test fun `write completion supersedes an in flight refresh of the affected folder`() = runTest {
        val reads = mutableListOf<Continuation<FolderContents>>()
        val browser = FolderBrowser("printer", this) { _, _ -> suspendCoroutine { reads += it } }
        browser.refresh(); runCurrent()
        reads[0].resume(FolderContents(listOf(fileA), emptyList())); runCurrent()
        val writtenIn = browser.state.value.location
        browser.refresh(); runCurrent()
        browser.refreshIfAffected(writtenIn); runCurrent()
        reads[2].resume(FolderContents(emptyList(), emptyList())); runCurrent()
        reads[1].resume(FolderContents(listOf(fileA), emptyList())); runCurrent()
        assertFalse(browser.state.value.loading)
        assertTrue(browser.state.value.files.isEmpty())
    }

    @Test fun `a write finishing in the old folder does not interrupt the new folder load`() = runTest {
        val reads = mutableListOf<Pair<PrinterFolder?, Continuation<FolderContents>>>()
        val browser = FolderBrowser("printer", this) { _, folder -> suspendCoroutine { reads += folder to it } }
        browser.refresh(); runCurrent()
        reads[0].second.resume(FolderContents(emptyList(), listOf(a))); runCurrent()
        val root = browser.state.value
        browser.open(root.requestId, a); runCurrent()
        browser.refreshIfAffected(root.location); runCurrent()
        assertEquals(listOf(null, a), reads.map { it.first })
        reads[1].second.resume(FolderContents(listOf(fileA), listOf(b))); runCurrent()
        assertEquals(listOf(a), browser.state.value.trail)
        assertEquals(listOf(fileA), browser.state.value.files)
    }

    @Test fun `identical rows after refresh do not reauthorize an old confirmation`() = runTest {
        val rows = FolderContents(listOf(fileA), emptyList())
        val browser = FolderBrowser("printer", this) { _, _ -> rows }
        browser.refresh()
        runCurrent()
        val previous = browser.state.value.requestId
        assertNotNull(browser.authorize(previous, listOf(fileA)))

        browser.refresh()
        runCurrent()
        assertEquals(rows.files, browser.state.value.files)
        assertNull(browser.authorize(previous, listOf(fileA)))
        assertNotNull(browser.authorize(browser.state.value.requestId, listOf(fileA)))
    }

    @Test fun `folder changes from another printer do not reload the current printer`() = runTest {
        var reads = 0
        val browser = FolderBrowser("printer", this) { _, _ ->
            reads++
            FolderContents(emptyList(), emptyList())
        }
        browser.refresh()
        runCurrent()
        val shown = browser.state.value
        browser.refreshIfAffected(shown.location.copy(printerId = "other"))
        runCurrent()

        assertEquals(1, reads)
        assertNotNull(browser.authorize(shown.requestId))
    }

    @Test fun `upload destination cannot silently fall back to the library root`() {
        assertEquals(UploadDestination.Library("a"), UploadDestination.forFolder(DriverType.BAMBUDDY, a))
        assertEquals(UploadDestination.Library("A/B"), UploadDestination.forFolder(DriverType.BAMBU_LAN, b))
        assertEquals(UploadDestination.Library(null), UploadDestination.forFolder(DriverType.MOONRAKER, null))
        val moonraker = UploadDestination.forFolder(DriverType.MOONRAKER, b) as UploadDestination.Library
        assertNull(moonraker.folder)
        assertEquals("A/B/cube.gcode", moonraker.uploadName("cube.gcode"))
        assertNull(moonraker.uploadName("../cube.gcode"))
        assertTrue(UploadDestination.forFolder(DriverType.MOONRAKER, a.copy(path = null)) is UploadDestination.Unsupported)
    }
}
