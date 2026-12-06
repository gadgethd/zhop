package io.github.hermesgadget.zhop.driver.bambu

import android.annotation.SuppressLint
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * The smallest MQTT 3.1.1 client needed for Bambu Lab's LAN-only transport.
 *
 * Bambu printers expose an MQTT broker on port 8883 using the access code as the
 * password and a self-signed certificate. Pulling in a general MQTT client also
 * pulls an Android service and a lot of unused surface, so this transport only
 * implements CONNECT, SUBSCRIBE, PUBLISH, PING and the two packet types the
 * printer sends back. All calls are blocking; the driver wraps them in IO
 * dispatchers.
 */
internal class BambuMqttClient(
    private val host: String,
    private val serial: String,
    private val accessCode: String,
) {
    private var socket: SSLSocket? = null
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    private val nextPacketId = AtomicInteger(1)

    val reportTopic: String get() = "device/$serial/report"
    val requestTopic: String get() = "device/$serial/request"

    fun connect(timeoutMs: Int = 8_000) {
        val context = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(TrustAll), SecureRandom())
        }
        val raw = context.socketFactory.createSocket()
        raw.connect(InetSocketAddress(host, 8883), timeoutMs)
        raw.soTimeout = timeoutMs
        val ssl = raw as SSLSocket
        ssl.startHandshake()
        socket = ssl
        input = DataInputStream(BufferedInputStream(ssl.inputStream))
        output = DataOutputStream(BufferedOutputStream(ssl.outputStream))

        val clientId = "zhop-${UUID.randomUUID().toString().take(12)}"
        val connect = mqttString("MQTT") +
            byteArrayOf(4, 0xC2.toByte()) +
            short(60) +
            mqttString(clientId) +
            mqttString("bblp") +
            mqttString(accessCode)
        sendPacket(0x10, connect)
        val response = readPacket(timeoutMs) ?: throw IOException("Bambu LAN did not answer MQTT CONNECT")
        if (response.first ushr 4 != 2 || response.second.size < 2) {
            throw IOException("Bambu LAN returned an invalid MQTT CONNACK")
        }
        if (response.second[1].toInt() != 0) {
            throw IOException("Bambu LAN rejected the access code (MQTT ${response.second[1].toInt()})")
        }
        ssl.soTimeout = 0
    }

    fun subscribe(topic: String) {
        val packetId = nextPacketId.getAndIncrement() and 0xFFFF
        val body = short(if (packetId == 0) 1 else packetId) + mqttString(topic) + byteArrayOf(0)
        sendPacket(0x82, body)
        val deadline = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < deadline) {
            val response = readPacket(8_000) ?: break
            val type = response.first ushr 4
            if (type == 9) {
                val returnCode = response.second.getOrNull(2)?.toInt() ?: 0x80
                if (returnCode >= 0x80) {
                    throw IOException("Bambu LAN rejected the status subscription")
                }
                return
            }
        }
        throw IOException("Bambu LAN did not acknowledge the status subscription")
    }

    fun pushAll() {
        publish(requestTopic, """{"pushing":{"sequence_id":"1","command":"pushall"}}""")
    }

    /**
     * Publish and wait for PUBACK when QoS 1 is requested. Bambu asks for QoS 1
     * on pause/resume/stop; the extra acknowledgement makes command failures
     * visible instead of silently firing into a closed socket.
     */
    fun publish(topic: String, payload: String, qos: Int = 0) {
        val packetId = if (qos > 0) nextPacketId.getAndIncrement() and 0xFFFF else 0
        val body = mqttString(topic) +
            (if (qos > 0) short(if (packetId == 0) 1 else packetId) else ByteArray(0)) +
            payload.toByteArray(Charsets.UTF_8)
        sendPacket(0x30 or ((qos and 0x03) shl 1), body)
        if (qos > 0) {
            val deadline = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < deadline) {
                val response = readPacket(8_000) ?: break
                if (response.first ushr 4 == 4) return
            }
            throw IOException("Bambu LAN did not acknowledge the command")
        }
    }

    /** Returns the next PUBLISH payload, or null when the read timed out. */
    fun readPublish(timeoutMs: Int = 0): String? {
        while (true) {
            val packet = readPacket(timeoutMs) ?: return null
            val type = packet.first ushr 4
            if (type == 3) return parsePublish(packet.first, packet.second)
            if (type == 13) continue
        }
    }

    fun ping() {
        sendPacket(0xC0, ByteArray(0))
    }

    fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun parsePublish(header: Int, body: ByteArray): String {
        if (body.size < 2) throw IOException("Bambu LAN sent an empty MQTT PUBLISH")
        val topicLength = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        var offset = 2 + topicLength
        val qos = (header shr 1) and 0x03
        if (qos > 0) offset += 2
        if (offset > body.size) throw IOException("Bambu LAN sent a malformed MQTT PUBLISH")
        return body.copyOfRange(offset, body.size).toString(Charsets.UTF_8)
    }

    private fun sendPacket(header: Int, body: ByteArray) {
        val out = output
        out.writeByte(header)
        writeRemainingLength(out, body.size)
        out.write(body)
        out.flush()
    }

    private fun readPacket(timeoutMs: Int): Pair<Int, ByteArray>? {
        val ssl = socket ?: throw IOException("Bambu LAN MQTT is not connected")
        ssl.soTimeout = timeoutMs.coerceAtLeast(1)
        try {
            val header = input.readUnsignedByte()
            var multiplier = 1
            var length = 0
            var encoded: Int
            do {
                encoded = input.readUnsignedByte()
                length += (encoded and 0x7F) * multiplier
                multiplier *= 128
                if (multiplier > 128 * 128 * 128) throw IOException("Bambu LAN sent an invalid MQTT length")
            } while (encoded and 0x80 != 0)
            val body = ByteArray(length)
            input.readFully(body)
            return header to body
        } catch (e: SocketTimeoutException) {
            return null
        } catch (e: EOFException) {
            throw IOException("Bambu LAN closed the MQTT connection", e)
        }
    }

    private fun writeRemainingLength(out: DataOutputStream, length: Int) {
        var value = length
        do {
            var digit = value % 128
            value /= 128
            if (value > 0) digit = digit or 0x80
            out.writeByte(digit)
        } while (value > 0)
    }

    private fun mqttString(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return short(bytes.size) + bytes
    }

    private fun short(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    // Bambu printers present a self-signed certificate; the LAN access code is
    // the authentication factor. The socket is still TLS encrypted and the host
    // is restricted to a private address by BambuLanDriver.
    @SuppressLint("CustomX509TrustManager")
    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
