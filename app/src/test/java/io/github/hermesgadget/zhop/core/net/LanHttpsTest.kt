package io.github.hermesgadget.zhop.core.net

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class LanHttpsTest {
    @Test fun acceptsAnExplicitlyTrustedLanCertificate() = withServer { server ->
        server.enqueue(MockResponse().setBody("trusted endpoint"))
        val url = server.url("/").newBuilder().host("localhost").build()
        trustedClient().newCall(Request.Builder().url(url).build()).execute().use {
            assertEquals("trusted endpoint", it.body?.string())
        }
    }

    @Test fun defaultPlatformTrustRejectsAnUnknownCertificate() = withServer { server ->
        val url = server.url("/").newBuilder().host("localhost").build()
        assertThrows(SSLHandshakeException::class.java) {
            LanHttp.client().newCall(Request.Builder().url(url).build()).execute().close()
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun trustingACertificateDoesNotWaiveHostnameChecks() = withServer { server ->
        val url = server.url("/").newBuilder().host("127.0.0.1").build()
        assertThrows(SSLPeerUnverifiedException::class.java) {
            trustedClient().newCall(Request.Builder().url(url).build()).execute().close()
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun trustedHttpsStillDoesNotFollowRedirects() = withServer { server ->
        val url = server.url("/").newBuilder().host("localhost").build()
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", url.newBuilder().addPathSegment("other").build().toString()))
        trustedClient().newCall(Request.Builder().url(url).build()).execute().use { assertEquals(302, it.code) }
        assertEquals(1, server.requestCount)
    }

    @Test fun defaultHttpsPolicyRejectsPublicIpDuringDnsWithoutConnecting() {
        assertThrows(UnknownHostException::class.java) { LanHttp.client().dns.lookup("8.8.8.8") }
    }

    private fun withServer(test: (MockWebServer) -> Unit) = MockWebServer().use { server ->
        server.useHttps(fixture.first.socketFactory, false)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        test(server)
    }

    private fun trustedClient(): OkHttpClient {
        val trustManager = fixture.second
        val clientContext = SSLContext.getInstance("TLS").also { it.init(null, arrayOf(trustManager), null) }
        return LanHttp.configure(OkHttpClient.Builder().sslSocketFactory(clientContext.socketFactory, trustManager)).build()
    }

    companion object {
        @ClassRule @JvmField val scratch = TemporaryFolder(File("build"))

        // Generate a test certificate with no persistent or checked-in private key.
        private val fixture by lazy {
            val file = File(scratch.root, "loopback.p12")
            val password = UUID.randomUUID().toString()
            val keytool = File(System.getProperty("java.home"), "bin/keytool")
            val process = ProcessBuilder(
                keytool.absolutePath, "-genkeypair", "-alias", "loopback", "-keyalg", "EC",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", file.absolutePath, "-storepass", password,
            ).redirectErrorStream(true).start()
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Timed out generating the loopback test certificate")
            }
            check(process.exitValue() == 0) { "Could not generate the loopback test certificate" }
            val keys = KeyStore.getInstance("PKCS12").also { store ->
                file.inputStream().use { store.load(it, password.toCharArray()) }
            }
            val keyManager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                .also { it.init(keys, password.toCharArray()) }
            val serverContext = SSLContext.getInstance("TLS").also { it.init(keyManager.keyManagers, null, null) }
            val trustStore = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("loopback", keys.getCertificate("loopback"))
            }
            val trustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(trustStore) }.trustManagers.filterIsInstance<X509TrustManager>().single()
            serverContext to trustManager
        }
    }
}
