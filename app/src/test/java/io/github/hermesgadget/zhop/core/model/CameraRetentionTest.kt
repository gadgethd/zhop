package io.github.hermesgadget.zhop.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraRetentionTest {
    private fun snapshot(
        cameraUrl: String? = null,
        cameraStreamUrl: String? = null,
        updatedAt: Long = 1_000L,
        webcams: List<WebcamConfig> = emptyList(),
    ) = PrinterSnapshot(
        printerId = "printer",
        cameraUrl = cameraUrl,
        cameraStreamUrl = cameraStreamUrl,
        updatedAt = updatedAt,
        webcams = webcams,
    )

    @Test
    fun transientCameraOmissionKeepsTheLastKnownLink() {
        val previous = snapshot(
            cameraUrl = "http://camera/snapshot",
            cameraStreamUrl = "http://camera/stream",
            updatedAt = 1_000L,
        )
        val next = snapshot(updatedAt = 2_000L)

        val retained = next.retainCamera(previous, now = 2_000L)

        assertEquals(previous.cameraUrl, retained.cameraUrl)
        assertEquals(previous.cameraStreamUrl, retained.cameraStreamUrl)
        assertTrue(retained.hasCamera)
    }

    @Test
    fun cameraOmissionAfterTheRetentionWindowClearsTheLink() {
        val previous = snapshot(
            cameraUrl = "http://camera/snapshot",
            updatedAt = 1_000L,
        )
        val next = snapshot(updatedAt = 10_000L)

        val retained = next.retainCamera(previous, now = 10_000L, maxAgeMs = 2_000L)

        assertNull(retained.cameraUrl)
        assertNull(retained.cameraStreamUrl)
        assertFalse(retained.hasCamera)
    }

    @Test
    fun firstSnapshotWithoutCameraDoesNotInventACamera() {
        val first = snapshot(updatedAt = 1_000L)

        val retained = first.retainCamera(snapshot(updatedAt = 0L), now = 1_000L)

        assertNull(retained.cameraUrl)
        assertFalse(retained.hasCamera)
    }

    @Test
    fun aNewCameraObservationReplacesTheRetainedLink() {
        val previous = snapshot(
            cameraUrl = "http://old/snapshot",
            cameraStreamUrl = "http://old/stream",
            updatedAt = 1_000L,
        )
        val replacement = snapshot(
            cameraUrl = "http://new/snapshot",
            cameraStreamUrl = "http://new/stream",
            updatedAt = 2_000L,
        )

        val retained = replacement.retainCamera(previous, now = 2_000L)

        assertEquals(replacement.cameraUrl, retained.cameraUrl)
        assertEquals(replacement.cameraStreamUrl, retained.cameraStreamUrl)
    }

    @Test
    fun webcamOnlyMetadataCountsAsACameraObservation() {
        val webcam = WebcamConfig(
            id = "chamber",
            name = "Chamber camera",
            streamUrl = "http://camera/stream",
            snapshotUrl = "http://camera/snapshot",
        )
        val retained = snapshot(updatedAt = 2_000L).retainCamera(
            snapshot(updatedAt = 1_000L, webcams = listOf(webcam)),
            now = 2_000L,
        )

        assertEquals(listOf(webcam), retained.webcams)
        assertTrue(retained.hasCamera)
    }
}
