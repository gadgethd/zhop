package io.github.hermesgadget.zhop.ui.settings

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class ManualExportTest {
    @Test fun recreatedPickerConsumesRetainedSnapshotOnce() = runTest {
        val request = ManualExport(this)
        val destination = ByteArrayOutputStream()
        val json = """{"name":"Lab π"}"""
        request.prepare { json }
        val callback = request::write
        callback({ destination }, { destination.toByteArray().inputStream() })
        assertEquals(json, destination.toString("UTF-8"))
        assertTrue(runCatching { callback({ destination }, { null }) }.isFailure)
    }

    @Test fun missingStreamCloseFailureAndTruncationAreNotSuccess() = runTest {
        val request = ManualExport(this)
        for (output in listOf(null, object : ByteArrayOutputStream() {
            override fun close() = throw IOException()
        }, ByteArrayOutputStream())) {
            request.prepare { "{}" }
            assertTrue(runCatching { request.write({ output }, { "{".byteInputStream() }) }.isFailure)
        }
        request.prepare { "{}" }
        request.cancel()
        assertTrue(runCatching { request.write({ ByteArrayOutputStream() }, { "{}".byteInputStream() }) }.isFailure)
    }
}
