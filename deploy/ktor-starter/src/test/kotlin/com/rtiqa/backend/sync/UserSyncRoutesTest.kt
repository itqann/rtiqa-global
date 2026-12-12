package com.rtiqa.backend.sync

import com.rtiqa.backend.auth.signedTestJwt
import com.rtiqa.backend.auth.testBearer
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class UserSyncRoutesTest {

    private fun Application.testUserSyncModule(
        repository: UserSyncRepository
    ) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                encodeDefaults = true
            })
        }
        install(Authentication) { signedTestJwt() }

        routing {
            userSyncRoutes(
                userSyncRepository = repository,
                authProvider = "auth-jwt",
                transactionRunner = { null },
                aiGenerator = { "Test educational response" }
            )
        }
    }

    @Test
    fun testAiGenerateEndpoint() = testApplication {
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.post("/api/v1/ai/generate") {
            header(HttpHeaders.Authorization, testBearer(UUID.randomUUID()))
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"كيف أطور سرعة الحساب الذهني؟","isArabic":true}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("isServerProcessed"))
        assertTrue(body.contains("gemini-1.5-flash"))
    }

    @Test
    fun testAiGenerateBadRequestWhenBlank() = testApplication {
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.post("/api/v1/ai/generate") {
            header(HttpHeaders.Authorization, testBearer(UUID.randomUUID()))
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"","isArabic":true}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testUserProfileRejectsUntrustedHeader() = testApplication {
        val testUserId = UUID.randomUUID()
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.get("/api/v1/user/profile") {
            header("X-User-Id", testUserId.toString())
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testUserProfileUnauthorizedWhenNoIdentity() = testApplication {
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.get("/api/v1/user/profile")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testChildSafetyEndpoint() = testApplication {
        val testUserId = UUID.randomUUID()
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.put("/api/v1/user/child-safety") {
            header(HttpHeaders.Authorization, testBearer(testUserId))
            contentType(ContentType.Application.Json)
            setBody("""{"isChildMode":true,"parentConsentVerified":true,"maxDailyMinutes":45,"contentFilterLevel":"STRICT"}""")
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun testUserDataExportEndpoint() = testApplication {
        val testUserId = UUID.randomUUID()
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.get("/api/v1/user/export") {
            header(HttpHeaders.Authorization, testBearer(testUserId))
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun testDeleteAccountEndpoint() = testApplication {
        val testUserId = UUID.randomUUID()
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.delete("/api/v1/user/account") {
            header(HttpHeaders.Authorization, testBearer(testUserId))
        }

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue(response.bodyAsText().contains("false"))
    }

    @Test
    fun testOfflineSyncEndpoint() = testApplication {
        val testUserId = UUID.randomUUID()
        application {
            testUserSyncModule(UserSyncRepository())
        }

        val response = client.post("/api/v1/sync") {
            header(HttpHeaders.Authorization, testBearer(testUserId))
            contentType(ContentType.Application.Json)
            setBody("""
                {
                    "userId": "$testUserId",
                    "progressUpdates": [
                        {
                            "type": "game_record",
                            "game_type": "MATH_SPEED",
                            "difficulty": "MEDIUM",
                            "score": "150",
                            "xp_earned": "30"
                        },
                        {
                            "type": "challenge_record",
                            "challenge_id": "daily_math_1",
                            "current_progress": "1",
                            "target_count": "1",
                            "is_completed": "true",
                            "is_reward_claimed": "true",
                            "reset_timestamp": "1733900000000"
                        }
                    ]
                }
            """.trimIndent())
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun testSyncRejectsAnotherAccount() = testApplication {
        application { testUserSyncModule(UserSyncRepository()) }
        val response = client.post("/api/v1/sync") {
            header(HttpHeaders.Authorization, testBearer(UUID.randomUUID()))
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${UUID.randomUUID()}","progressUpdates":[]}""")
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun testAiRequiresAuthenticationAndHasBoundedQuota() = testApplication {
        application { testUserSyncModule(UserSyncRepository()) }
        val user = UUID.randomUUID()
        val unauthenticated = client.post("/api/v1/ai/generate") {
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"Math"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthenticated.status)
        repeat(7) { index ->
            val response = client.post("/api/v1/ai/generate") {
                header(HttpHeaders.Authorization, testBearer(user))
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Math"}""")
            }
            assertEquals(if (index < 6) HttpStatusCode.OK else HttpStatusCode.TooManyRequests, response.status)
        }
    }

    @Test
    fun testUnconfirmedChildSettingsAreNotReportedAsSaved() = testApplication {
        application { testUserSyncModule(UserSyncRepository()) }
        val response = client.put("/api/v1/user/child-safety") {
            header(HttpHeaders.Authorization, testBearer(UUID.randomUUID()))
            contentType(ContentType.Application.Json)
            setBody("""{"isChildMode":true,"parentConsentVerified":false,"maxDailyMinutes":45,"contentFilterLevel":"STRICT"}""")
        }
        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }
}
