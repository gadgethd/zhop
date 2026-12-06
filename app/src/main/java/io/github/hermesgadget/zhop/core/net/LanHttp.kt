package io.github.hermesgadget.zhop.core.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Every HTTP/WebSocket client in Zhop goes through this boundary: DNS only
 * returns private addresses, redirects are disabled, and a network interceptor
 * revalidates every actual connection (including a redirect if one is ever
 * enabled by mistake). This closes the application-interceptor redirect gap:
 * OkHttp follows redirects below `addInterceptor`, and it strips Authorization
 * but not custom API-key headers.
 */
object LanHttp {
    private val privateDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = InetAddress.getAllByName(hostname).toList()
            if (addresses.isEmpty() || addresses.any { !PrivateNetworkInterceptor.isPrivateAddress(it) }) {
                throw UnknownHostException("$hostname is not a private LAN address")
            }
            return addresses
        }
    }

    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(privateDns)

    fun client(
        connectTimeoutSeconds: Long = 5,
        readTimeoutSeconds: Long = 15,
        writeTimeoutSeconds: Long = 15,
    ): OkHttpClient = configure(
        OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS),
    ).addNetworkInterceptor(PrivateNetworkInterceptor()).build()
}
