package com.rtiqa.core.network

import com.rtiqa.core.network.interceptor.NetworkRetryInterceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkRetryTest {
    private val client = OkHttpClient.Builder()
        .addInterceptor(NetworkRetryInterceptor(maxRetries = 3, initialDelayMs = 0))
        .build()

    @Test
    fun finalUnavailableResponseRemainsReadableAfterRetries() {
        MockWebServer().use { server ->
            repeat(3) { server.enqueue(MockResponse().setResponseCode(503).setBody("attempt-$it")) }
            val request = Request.Builder().url(server.url("/api/v1/games/records")).build()
            client.newCall(request).execute().use { response ->
                assertEquals(503, response.code)
                assertEquals("attempt-2", response.body!!.string())
            }
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun authenticationFailuresAreNeverRetriedByTheNetworkInterceptor() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
            server.enqueue(MockResponse().setResponseCode(200))
            val request = Request.Builder().url(server.url("/api/v1/auth/refresh")).build()
            client.newCall(request).execute().use { response ->
                assertEquals(503, response.code)
                assertEquals("unavailable", response.body!!.string())
            }
            assertEquals(1, server.requestCount)
        }
    }
}
