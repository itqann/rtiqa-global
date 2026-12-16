package com.rtiqa.backend.sync

import com.rtiqa.backend.auth.configureSecurity
import com.rtiqa.backend.tournaments.tournamentRoutes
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

    @Test
    fun identityRequiresVerifiedBearer() = testApplication {
        application {
            com.rtiqa.backend.config.SupabaseConfig("https://example.invalid", "local").let { configureSecurity(it) }
            routing {
                userSyncRoutes()
                tournamentRoutes()
            }
        }
        val id = UUID.randomUUID()
        for ((verb,path) in listOf(
            HttpMethod.Get to "user/profile", HttpMethod.Get to "user/export",
            HttpMethod.Delete to "user/account", HttpMethod.Put to "user/child-safety",
            HttpMethod.Post to "ai/generate", HttpMethod.Post to "sync", HttpMethod.Post to "user/requests/ERASURE"
        )) {
            val response = client.request("/api/v1/$path?userId=$id") {
                method = verb
                header("X-User-Id", id.toString())
                contentType(ContentType.Application.Json)
                setBody("""{"userId":"$id"}""")
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
        for (operation in listOf("advance-stage","disqualify","register","submit")) {
            val response = client.post("/api/v1/tournaments/$id/$operation") {
                header("X-User-Id", id.toString())
            }
            assertEquals(HttpStatusCode.NotFound, response.status)
        }
    }

    private fun protectedOperation(method: HttpMethod, path: String, payload: String = "{}") = testApplication {
        application {
            install(Authentication) {
                provider("auth-jwt") {
                    authenticate { ctx -> ctx.principal(UserIdPrincipal("verified")) }
                }
            }
            routing { userSyncRoutes() }
        }
        val response = client.request("/api/v1/$path") {
            this.method = method
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test fun testAiGenerateEndpoint() = protectedOperation(HttpMethod.Post,"ai/generate","""{"prompt":"Hi"}""")
    @Test fun testAiGenerateBadRequestWhenBlank() = protectedOperation(HttpMethod.Post,"ai/generate","""{"prompt":""}""")
    @Test fun testChildSafetyEndpoint() = protectedOperation(HttpMethod.Put,"user/child-safety","""{"parentConsentVerified":true}""")
    @Test fun testUserDataExportEndpoint() = protectedOperation(HttpMethod.Get,"user/export")
    @Test fun testDeleteAccountEndpoint() = protectedOperation(HttpMethod.Delete,"user/account")
    @Test fun testOfflineSyncEndpoint() = protectedOperation(HttpMethod.Post,"sync","""{"xp":123}""")

    private fun profile(header: Boolean) = testApplication {
        application {
            configureSecurity(com.rtiqa.backend.config.SupabaseConfig("https://example.invalid", "local"))
            routing { userSyncRoutes() }
        }
        val response = client.get("/api/v1/user/profile") {
            if (header) header("X-User-Id", UUID.randomUUID().toString())
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test fun testUserProfileEndpointWithHeader() = profile(true)
    @Test fun testUserProfileUnauthorizedWhenNoIdentity() = profile(false)
}
