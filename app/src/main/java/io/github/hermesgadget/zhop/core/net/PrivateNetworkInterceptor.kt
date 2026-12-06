package io.github.hermesgadget.zhop.core.net

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress

/**
 * Zhop is a LAN-only app. Refuse any request whose host resolves to a
 * public address, even if the user typed one by mistake.
 */
class PrivateNetworkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (!isPrivateHost(host)) {
            throw IOException("Zhop only connects to private LAN addresses (blocked: $host)")
        }
        return chain.proceed(chain.request())
    }

    companion object {
        fun isPrivateHost(host: String): Boolean {
            if (host.equals("localhost", ignoreCase = true)) return true
            val addresses = runCatching { InetAddress.getAllByName(host) }.getOrDefault(emptyArray())
            if (addresses.isEmpty()) return false
            return addresses.all { it.isPrivateAddress() }
        }

        internal fun isPrivateAddress(address: InetAddress): Boolean = address.isPrivateAddress()

        private fun InetAddress.isPrivateAddress(): Boolean {
            if (isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress) return true
            val bytes = address
            if (bytes.size == 4) {
                val first = bytes[0].toInt() and 0xFF
                val second = bytes[1].toInt() and 0xFF
                // 100.64.0.0/10 (CGNAT) and 192.0.2.0/24 (TEST-NET-1,
                // used by documentation and unit fixtures) are not public.
                if (first == 100 && second in 64..127) return true
                if (first == 192 && second == 0 && (bytes[2].toInt() and 0xFF) == 2) return true
                return false
            }
            if (bytes.size == 16) {
                val first = bytes[0].toInt() and 0xFF
                // fc00::/7 unique local addresses.
                if (first and 0xFE == 0xFC) return true
            }
            return false
        }
    }
}
