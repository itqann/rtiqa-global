package com.rtiqa.mobile

import com.rtiqa.core.network.client.NetworkClientProvider
import com.rtiqa.core.network.client.RestApiConfig
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Only compiled for the opt-in staging instrumentation run. No credentials or writes. */
class CloudRunSmokeTest {
    @Test
    fun publicReadinessAndProtectedCourseEndpoint() {
        val base = RestApiConfig.getBaseUrl()
        assertEquals("https://rtiqa-ktor-api-34871623051.asia-south1.run.app/", base)
        val request = URL(base + "health").openConnection() as HttpsURLConnection
        try {
            request.instanceFollowRedirects = false
            request.connectTimeout = 20_000
            request.readTimeout = 30_000
            assertEquals(200, request.responseCode)
            val health = JSONObject(request.inputStream.bufferedReader().use { it.readText() })
            assertEquals("UP", health.getString("status"))
            assertEquals("UP", health.getString("database"))
        } finally {
            request.disconnect()
        }
        runBlocking {
            val response = NetworkClientProvider.apiService.getCourses()
            response.errorBody()?.close()
            assertEquals(401, response.code())
        }
    }
}
