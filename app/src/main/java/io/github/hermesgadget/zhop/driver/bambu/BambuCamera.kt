package io.github.hermesgadget.zhop.driver.bambu

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * A1/P1 chamber camera over TLS on port 6000.
 *
 * The printer sends an 80-byte little-endian auth packet challenge response and
 * then a stream of 16-byte frame headers followed by JPEG payloads. This carries
 * no MQTT data, so it is a separate socket from the status connection.
 */
internal class BambuJpegCamera private constructor(private val socket: Socket) : Closeable {
    private val input = DataInputStream(socket.getInputStream().buffered(64 * 1024))

    fun nextFrame(): ByteArray {
        val header = ByteArray(HEADER)
        try {
            input.readFully(header)
        } catch (e: EOFException) {
            throw IOException("Bambu camera closed the stream", e)
        }
        val size = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
        if (size !in MIN_FRAME..MAX_FRAME) throw IOException("Implausible camera frame size $size")
        val jpeg = ByteArray(size)
        input.readFully(jpeg)
        if (jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) throw IOException("Camera frame is not JPEG")
        return jpeg
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val HEADER = 16
        private const val MIN_FRAME = 4
        private const val MAX_FRAME = 8 * 1024 * 1024

        fun open(host: String, accessCode: String, timeoutMs: Int = 8_000): BambuJpegCamera {
            val socket = BambuTls.factory.createSocket()
            try {
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(host, 6000), timeoutMs)
                socket.getOutputStream().apply {
                    write(authPacket("bblp", accessCode))
                    flush()
                }
                socket.soTimeout = 0
                return BambuJpegCamera(socket)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
        }

        private fun authPacket(username: String, accessCode: String): ByteArray =
            ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x40)
                putInt(0x3000)
                putInt(0)
                putInt(0)
                put(field(username))
                put(field(accessCode))
            }.array()

        private fun field(value: String): ByteArray {
            val bytes = value.toByteArray(Charsets.US_ASCII)
            require(bytes.size <= 32) { "Camera auth field longer than 32 bytes" }
            return bytes.copyOf(32)
        }
    }
}

/**
 * Loopback-only HTTP bridge so the existing Compose MJPEG/snapshot camera UI and
 * notification image loader can consume Bambu's proprietary camera stream. The
 * camera socket itself stays inside this process; only 127.0.0.1 is exposed.
 */
internal class BambuCameraHub(
    private val host: String,
    private val accessCode: String,
) : Closeable {
    private val latest = AtomicReference<ByteArray?>(null)
    private val activeCamera = AtomicReference<BambuJpegCamera?>(null)
    private val token = java.util.UUID.randomUUID().toString().replace("-", "")
    @Volatile private var running = true
    private var server: ServerSocket? = null
    private var reader: Thread? = null
    private var acceptor: Thread? = null

    fun start() {
        if (server != null) return
        server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        reader = thread(name = "bambu-camera-$host", isDaemon = true) { readFrames() }
        acceptor = thread(name = "bambu-camera-http-$host", isDaemon = true) { accept() }
    }

    fun hasFrame(): Boolean = latest.get() != null

    fun snapshotUrl(): String? = server?.let { "http://127.0.0.1:${it.localPort}/snapshot.jpg?token=$token" }

    fun streamUrl(): String? = server?.let { "http://127.0.0.1:${it.localPort}/stream.mjpg?token=$token" }

    override fun close() {
        running = false
        runCatching { activeCamera.getAndSet(null)?.close() }
        runCatching { server?.close() }
        reader?.interrupt()
        acceptor?.interrupt()
        reader = null
        acceptor = null
        server = null
        latest.set(null)
    }

    private fun readFrames() {
        while (running) {
            try {
                BambuJpegCamera.open(host, accessCode).use { camera ->
                    activeCamera.set(camera)
                    while (running) {
                        latest.set(camera.nextFrame())
                    }
                }
            } catch (_: Exception) {
                activeCamera.set(null)
                runCatching { Thread.sleep(2_000) }
            }
        }
    }

    private fun accept() {
        while (running) {
            val socket = runCatching { server?.accept() }.getOrNull() ?: break
            thread(isDaemon = true) { serve(socket) }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use { client ->
            val input = BufferedInputStream(client.inputStream)
            val request = readLine(input) ?: return
            val path = request.split(' ').getOrNull(1) ?: return
            val output = BufferedOutputStream(client.outputStream)
            if (!path.substringAfter('?', "").split('&').contains("token=$token")) {
                output.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            if (path.substringBefore('?') == "/stream.mjpg") {
                output.write(
                    (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII),
                )
                output.flush()
                while (running) {
                    val frame = latest.get() ?: run {
                        Thread.sleep(100)
                        continue
                    }
                    output.write("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n".toByteArray())
                    output.write(frame)
                    output.write("\r\n".toByteArray())
                    output.flush()
                    Thread.sleep(200)
                }
            } else {
                val frame = awaitFrame()
                if (frame == null) {
                    output.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
                } else {
                    output.write(
                        (
                            "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: image/jpeg\r\n" +
                                "Content-Length: ${frame.size}\r\n" +
                                "Cache-Control: no-cache\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(Charsets.US_ASCII),
                    )
                    output.write(frame)
                }
                output.flush()
            }
            }
        } catch (_: Exception) {
            // A viewer navigating away closes the socket mid-write; that is not
            // an app failure and must not take down the process.
        }
    }

    private fun awaitFrame(): ByteArray? {
        repeat(50) {
            latest.get()?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() < 8_192) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return bytes.toString(Charsets.US_ASCII.name())
    }
}
