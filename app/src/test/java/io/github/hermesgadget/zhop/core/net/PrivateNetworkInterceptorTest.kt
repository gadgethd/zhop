package io.github.hermesgadget.zhop.core.net

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateNetworkInterceptorTest {
    @Test
    fun acceptsPrivateLanAddresses() {
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("192.168.1.10"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("10.0.0.5"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("172.16.4.2"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("127.0.0.1"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("100.64.0.1"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("localhost"))
        assertTrue(PrivateNetworkInterceptor.isPrivateHost("192.0.2.10"))
    }

    @Test
    fun rejectsPublicAddresses() {
        assertFalse(PrivateNetworkInterceptor.isPrivateHost("8.8.8.8"))
        assertFalse(PrivateNetworkInterceptor.isPrivateHost("1.1.1.1"))
        assertFalse(PrivateNetworkInterceptor.isPrivateHost("172.32.0.1"))
        assertFalse(PrivateNetworkInterceptor.isPrivateHost("example.invalid"))
    }

    @Test
    fun lanClientDoesNotFollowARedirectToAPublicHost() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "http://8.8.8.8/steal"),
        )
        server.start()
        try {
            val response = LanHttp.client().newCall(
                Request.Builder().url(server.url("/")).build(),
            ).execute()
            response.use {
                assertEquals(302, it.code)
                assertEquals(1, server.requestCount)
            }
        } finally {
            server.shutdown()
        }
    }
}
