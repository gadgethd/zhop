package io.github.hermesgadget.zhop.core.camera

import io.github.hermesgadget.zhop.core.model.WebcamConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CameraFrameSourceTest {
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 42, 23, 0xff.toByte(), 0xd9.toByte())

    @Test fun samplesUncachedSnapshotWithoutRewritingUrl() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(jpeg)))
            val camera = WebcamConfig("a", "A", snapshotUrl = server.url("/snapshot?token=test%2F123").toString(), rotation = 90, flipH = true)
            val frame = CameraFrameSource.sample(camera) as TimelapseSample.Frame
            assertArrayEquals(jpeg, frame.bytes)
            assertEquals(90, frame.rotation)
            assertTrue(frame.flipH)
            val request = server.takeRequest()
            assertEquals("/snapshot?token=test%2F123", request.path)
            assertEquals("no-cache", request.getHeader("Cache-Control"))
        }
    }

    @Test fun badSnapshotFallsBackToOneMjpegFrame() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html>Camera unavailable</html>"))
            val body = Buffer().writeUtf8("--sample\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.size}\r\n\r\n")
                .write(jpeg).writeUtf8("\r\n--sample--\r\n")
            server.enqueue(MockResponse().setHeader("Content-Type", "multipart/x-mixed-replace; boundary=\"sample\"").setBody(body))
            val camera = WebcamConfig("a", "A", streamUrl = server.url("/video").toString(), snapshotUrl = server.url("/snapshot").toString())
            val frame = CameraFrameSource.sample(camera) as TimelapseSample.Frame
            assertArrayEquals(jpeg, frame.bytes)
            assertEquals("/snapshot", server.takeRequest().path)
            assertEquals("/video", server.takeRequest().path)
        }
    }

    @Test fun rejectsOversizedStillBeforeReadingIt() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("no").setHeader("Content-Length", "20000001"))
            val camera = WebcamConfig("a", "A", snapshotUrl = server.url("/snapshot").toString())
            assertEquals(TimelapseSample.Missing, CameraFrameSource.sample(camera))
        }
    }
}
