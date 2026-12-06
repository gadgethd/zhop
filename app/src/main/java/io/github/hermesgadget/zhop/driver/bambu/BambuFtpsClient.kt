package io.github.hermesgadget.zhop.driver.bambu

import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal implicit-FTPS client for a Bambu printer's SD-card storage (port 990).
 *
 * Bambu's vsftpd requires the data connection to resume the control connection's
 * TLS session. TLS stacks key their session cache by host and remote port, so the
 * data socket is a real connected socket that reports the control port; the same
 * [SSLSocketFactory] then offers the cached control session. This approach is
 * adapted from the GPLv3 Layerwatch protocol client.
 */
internal class BambuFtpsClient private constructor(
    private val socketFactory: SSLSocketFactory,
    private val host: String,
    private val port: Int,
    private val timeoutMs: Int,
    private val control: SSLSocket,
) : Closeable {
    data class Entry(
        val name: String,
        val size: Long?,
        val isDirectory: Boolean,
        val modifiedEpochSeconds: Long?,
    )

    private val reader = BufferedReader(InputStreamReader(control.inputStream, Charsets.UTF_8))
    private val writer: OutputStream = control.outputStream

    fun list(path: String): List<Entry> {
        val text = dataCommand("LIST $path") { it.readBytes() }.toString(Charsets.UTF_8)
        return text.lineSequence().mapNotNull(::parseListLine).toList()
    }

    fun retrieve(path: String): ByteArray {
        val out = ByteArrayOutputStream()
        dataCommand("RETR $path") { input ->
            input.copyTo(out, 64 * 1024)
            out
        }
        return out.toByteArray()
    }

    fun store(path: String, bytes: ByteArray) {
        uplinkCommand("STOR $path") { output ->
            output.write(bytes)
            output.flush()
        }
    }

    fun delete(path: String) {
        command("DELE $path", 250)
    }

    fun removeDirectory(path: String) {
        command("RMD $path", 250)
    }

    fun makeDirectory(path: String) {
        command("MKD $path", 257)
    }

    fun rename(from: String, to: String) {
        command("RNFR $from", 350)
        command("RNTO $to", 250)
    }

    override fun close() {
        runCatching { send("QUIT") }
        runCatching { control.close() }
    }

    private fun <T> dataCommand(command: String, consume: (InputStream) -> T): T {
        val (dataHost, dataPort) = passive()
        val raw = ControlPortSocket(port).apply {
            soTimeout = timeoutMs
            connect(InetSocketAddress(dataHost, dataPort), timeoutMs)
        }
        val data = socketFactory.createSocket(raw, host, port, true) as SSLSocket
        try {
            send(command)
            expect(reply(), 125, 150)
            data.startHandshake()
            val result = data.inputStream.use(consume)
            data.close()
            expect(reply(), 226, 250)
            return result
        } catch (e: Exception) {
            runCatching { data.close() }
            throw e
        }
    }

    private fun uplinkCommand(command: String, produce: (OutputStream) -> Unit) {
        val (dataHost, dataPort) = passive()
        val raw = ControlPortSocket(port).apply {
            soTimeout = timeoutMs
            connect(InetSocketAddress(dataHost, dataPort), timeoutMs)
        }
        val data = socketFactory.createSocket(raw, host, port, true) as SSLSocket
        try {
            send(command)
            expect(reply(), 125, 150)
            data.startHandshake()
            data.outputStream.use(produce)
            data.close()
            expect(reply(), 226, 250)
        } catch (e: Exception) {
            runCatching { data.close() }
            throw e
        }
    }

    private fun passive(): Pair<String, Int> {
        val reply = command("PASV", 227)
        val numbers = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""")
            .find(reply)
            ?.groupValues
            ?.drop(1)
            ?.map(String::toInt)
            ?: throw FtpsException(227, "Unparseable PASV reply: $reply")
        // The printer's advertised address can be 0.0.0.0 or a VPN-unreachable
        // interface; connect back to the address the user actually paired with.
        return host to (numbers[4] * 256 + numbers[5])
    }

    private fun command(command: String, vararg expected: Int): String {
        val verb = command.substringBefore(' ')
        send(command)
        val (code, text) = reply()
        // Never include the command or reply body: PASS carries the access code,
        // and the caller logs the exception on upload/delete failures.
        if (expected.isNotEmpty() && code !in expected) {
            throw FtpsException(code, "FTP $verb rejected with code $code")
        }
        return text
    }

    private fun send(command: String) {
        writer.write("$command\r\n".toByteArray(Charsets.UTF_8))
        writer.flush()
    }

    private fun expect(reply: Pair<Int, String>, vararg expected: Int) {
        if (reply.first !in expected) throw FtpsException(reply.first, "${reply.first} ${reply.second}")
    }

    private fun reply(): Pair<Int, String> {
        val first = reader.readLine() ?: throw IOException("FTP connection closed")
        val code = first.take(3).toIntOrNull() ?: throw IOException("Bad FTP reply: $first")
        var text = first
        if (first.getOrNull(3) == '-') {
            while (true) {
                val line = reader.readLine() ?: throw IOException("FTP connection closed")
                text += "\n$line"
                if (line.startsWith("$code ")) break
            }
        }
        return code to text.drop(4)
    }

    private class ControlPortSocket(private val reportedPort: Int) : Socket() {
        override fun getPort(): Int = if (isConnected) reportedPort else super.getPort()
    }

    companion object {
        fun connect(host: String, accessCode: String, timeoutMs: Int = 15_000): BambuFtpsClient {
            val factory = BambuTls.factory
            val raw = Socket().apply {
                soTimeout = timeoutMs
                connect(InetSocketAddress(host, 990), timeoutMs)
            }
            val control = factory.createSocket(raw, host, 990, true) as SSLSocket
            control.startHandshake()
            val client = BambuFtpsClient(factory, host, 990, timeoutMs, control)
            try {
                client.expect(client.reply(), 220)
                client.command("USER bblp", 331)
                client.command("PASS $accessCode", 230)
                client.command("PBSZ 0", 200)
                client.command("PROT P", 200)
                client.command("TYPE I", 200)
            } catch (e: Exception) {
                client.close()
                throw e
            }
            return client
        }

        internal fun parseListLine(line: String): Entry? {
            val parts = line.trim().split(Regex("""\s+"""), limit = 9)
            if (parts.size < 9) return null
            val size = parts[4].toLongOrNull() ?: return null
            val name = parts[8]
            if (name == "." || name == "..") return null
            val modified = parseModified(parts[5], parts[6], parts[7])
            return Entry(
                name = name,
                size = size,
                isDirectory = parts[0].startsWith("d"),
                modifiedEpochSeconds = modified,
            )
        }

        private fun parseModified(month: String, day: String, timeOrYear: String): Long? {
            return runCatching {
                val zone = TimeZone.getTimeZone("UTC")
                val now = java.util.Calendar.getInstance(zone)
                val text = if (timeOrYear.contains(':')) {
                    "$month $day ${now.get(java.util.Calendar.YEAR)} $timeOrYear"
                } else {
                    "$month $day $timeOrYear 00:00"
                }
                val format = SimpleDateFormat("MMM d yyyy HH:mm", Locale.US).apply { timeZone = zone }
                var seconds = format.parse(text)!!.time / 1000
                if (timeOrYear.contains(':') && seconds > now.timeInMillis / 1000 + 86_400) {
                    seconds = format.parse("$month $day ${now.get(java.util.Calendar.YEAR) - 1} $timeOrYear")!!.time / 1000
                }
                seconds
            }.getOrNull()
        }

    }
}

internal class FtpsException(val code: Int, message: String) : IOException(message)
