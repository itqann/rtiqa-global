package com.rtiqa.backend.auth

import com.rtiqa.backend.config.SupabaseConfig
import com.rtiqa.backend.database.SessionProfile
import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import java.net.InetSocketAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class IdentityFlowTest {
    private val address = "member@example.invalid"
    private val grant = SupabaseTokenResponse("private-access", "bearer", 3600, "private-refresh",
        SupabaseUser("account", address, email_confirmed_at = "2026-01-02T00:00:00Z"))
    private val config = SupabaseConfig("https://example.invalid", "test")

    private fun ApplicationTestBuilder.setup(provider: SupabaseAuthClient, validate: Boolean = true) {
        application {
            install(ContentNegotiation) { json() }
            configureSecurity(config)
            routing {
                authRoutes(provider, { _, _, name -> SessionProfile(null, name, 0, 0) }, { validate })
            }
            environment.monitor.subscribe(ApplicationStopped) { provider.close() }
        }
    }

    private suspend fun ApplicationTestBuilder.post(path: String, json: String) =
        client.post("/api/v1/auth/$path") {
            contentType(ContentType.Application.Json)
            setBody(json)
        }

    @Test fun providerFailuresAreDistinguishedWithoutReflectingUserData() = testApplication {
        var failure = 400 to "invalid_credentials"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/auth/v1/token") { exchange ->
            val (status, code) = failure
            val bytes = """{"error_code":"$code","msg":"$address"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            setup(SupabaseAuthClient(SupabaseConfig("http://127.0.0.1:${server.address.port}", "test")))
            for ((status, code, expected) in listOf(
                Triple(400,"invalid_credentials",401), Triple(400,"email_not_confirmed",403),
                Triple(429,"over_request_rate_limit",429), Triple(503,"provider_error",503)
            )) {
                failure = status to code
                val response = post("login", """{"email":"$address","password":"password1"}""")
                assertEquals(expected, response.status.value)
                assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
                assertFalse(response.bodyAsText().contains(address))
            }
        } finally { server.stop(0) }
    }

    @Test fun unconfirmedAnonymousAndCrossAccountTokensNeverCreateSessions() = testApplication {
        val rejected = mutableListOf<String>()
        var user = grant.user
        setup(object : SupabaseAuthClient(config) {
            override suspend fun login(request: LoginRequest) = Result.success(grant.copy(user = user))
            override suspend fun logout(token: String) = Result.success(Unit).also { rejected.add(token) }
        })
        for (candidate in listOf(grant.user.copy(email_confirmed_at = null), grant.user.copy(is_anonymous = true),
            grant.user.copy(email = "other@example.invalid"))) {
            user = candidate
            val response = post("login", """{"email":"$address","password":"abc"}""")
            assertEquals(401, response.status.value)
            assertFalse(response.bodyAsText().contains(grant.access_token))
        }
        assertEquals(3, rejected.size)
        assertEquals(400, post("login", """{"email":"$address","password":"a","passwordHash":"b"}""").status.value)
    }

    @Test fun rotatedGrantRequiresLiveSignedSession() = testApplication {
        var revoked = false
        setup(object : SupabaseAuthClient(config) {
            override suspend fun renew(token: String) = Result.success(grant)
            override suspend fun logout(token: String) = Result.success(Unit).also { revoked = true }
        }, validate = false)
        val response = post("refresh", """{"refresh_token":"refresh-value"}""")
        assertEquals(401, response.status.value)
        assertFalse(response.bodyAsText().contains(grant.refresh_token))
        assertTrue(revoked)
    }

    @Test fun confirmationAndResendDoNotExposeSessionsOrAccountExistence() = testApplication {
        setup(object : SupabaseAuthClient(config) {
            override suspend fun resend(email: String): Result<Unit> = if (email == address)
                Result.success(Unit) else Result.failure(AuthFailure(AuthIssue.DUPLICATE))
            override suspend fun confirm(input: Confirmation) = Result.success(Unit)
        })
        val a = post("resend", """{"email":"$address"}""")
        val b = post("resend", """{"email":"other@example.invalid"}""")
        assertEquals(202, a.status.value)
        assertEquals(a.status, b.status)
        assertEquals(a.bodyAsText(), b.bodyAsText())
        assertEquals(400, post("confirm", """{"email":"$address","code":"123"}""").status.value)
        val verified = post("confirm", """{"email":"$address","code":"123456"}""")
        assertEquals(204, verified.status.value)
        assertEquals("", verified.bodyAsText())
    }
}
