package io.github.hermesgadget.zhop.driver.bambu

import android.annotation.SuppressLint
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Bambu printers present self-signed certificates on their LAN ports. The access
 * code authenticates the client, and every caller restricts the target to a
 * private LAN host before constructing a socket. TLS is still used so the access
 * code and print data are encrypted on the local network.
 */
internal object BambuTls {
    @SuppressLint("CustomX509TrustManager")
    private val trust = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    val factory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trust), SecureRandom())
        }.socketFactory
    }
}
