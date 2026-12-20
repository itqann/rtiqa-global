package com.rtiqa.core.network

import com.rtiqa.core.network.api.*
import com.rtiqa.core.network.interceptor.RestAuthInterceptor
import com.rtiqa.core.network.interceptor.RestTenantInterceptor
import com.rtiqa.core.network.interceptor.NetworkRetryInterceptor
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class TutorTransportTest {
    @Test fun refusesQueuedTutorQuestionsAfterSessionOrSchoolSwitchAndNeverReplaysSpend() = runBlocking {
        MockWebServer().use { server ->
            val sessions = MockRestSessionStore().apply {
                token = "learner"
                _sessionId = "current-session"
                tenantId = "org"
            }
            val api = RetrofitNetworkClient.createApiService(OkHttpClient.Builder()
                .addInterceptor(RestAuthInterceptor(sessions))
                .addInterceptor(RestTenantInterceptor(sessions))
                .addInterceptor(NetworkRetryInterceptor()).build(), baseUrl = server.url("/").toString())
            server.enqueue(MockResponse().setBody("""{"en_PRIMARY":{"text":"Question","model":"rtiqa-daily-v1","isServerProcessed":true,"expected":"5","hint":"Count"}}"""))
            assertEquals("5", api.dailyTutor().body()!!.getValue("en_PRIMARY").expected)
            val daily = server.takeRequest()
            assertEquals("/api/v1/ai/daily", daily.path)
            assertEquals("GET", daily.method)
            assertEquals(0L, daily.bodySize)
            for (key in listOf("Authorization", "X-Tenant-Id", "X-No-Auth", "X-No-Tenant")) assertNull(daily.getHeader(key))
            val body = NetworkAiGenerateRequest(prompt = "Question", shareWithTutor = true)
            val owner = TutorSession("current-session", "org")
            server.enqueue(MockResponse().setResponseCode(503))
            for (past in listOf(TutorSession("old", "org"), TutorSession("current-session", "wrong-school"))) {
                assertTrue(runCatching { api.generateAiGuidance(body, past) }.exceptionOrNull() is java.io.IOException)
            }
            assertEquals(1, server.requestCount)
            assertEquals(503, api.generateAiGuidance(body, owner).code())
            assertEquals(2, server.requestCount)
            val sent = server.takeRequest()
            assertEquals("POST", sent.method)
            assertEquals("/api/v1/ai/generate", sent.path)
            assertEquals("org", sent.getHeader("X-Tenant-Id"))
            assertEquals("Bearer learner", sent.getHeader("Authorization"))
            val json = sent.body.readUtf8()
            assertFalse(json.contains(owner.id))
            assertTrue(json.contains("shareWithTutor"))
            assertFalse(body.toString().contains("Question"))
            server.enqueue(MockResponse().setBody("""{"available":true}"""))
            assertTrue(api.tutorAvailability(owner).body()!!.available)
            assertEquals("/api/v1/ai/availability", server.takeRequest().path)
            server.enqueue(MockResponse().setBody("""{"text":"missing provenance"}"""))
            assertTrue(runCatching { api.generateAiGuidance(body, owner) }.isFailure)
            server.enqueue(MockResponse().setBody("""{"text":"Answer","model":"gemini-test","isServerProcessed":true}"""))
            assertEquals("Answer", api.generateAiGuidance(body, owner).body()!!.text)
        }
    }
}
