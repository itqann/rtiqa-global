package com.rtiqa.backend.auth

import com.rtiqa.backend.config.SupabaseConfig
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecoveryTest {
    @Test fun languagePreferenceHonorsWeights() {
        assertEquals("fr-CA", requestLocale("en;q=0.3,fr-CA;q=0.9"))
        assertEquals("", requestLocale("ar;q=0"))
        assertEquals("", requestLocale("???"))
    }

    @Test fun recoveryRateLimitSharedAcrossCaseVariants() {
        var now = 0L
        val budget = AuthBudget { now }
        assertTrue(budget.accept("recover","A@B.co"))
        assertTrue(budget.accept("recover","a@b.co"))
        assertFalse(budget.accept("recover"," A@B.co "))
        assertTrue(budget.accept("verify","a@b.co"))
        now += 60_000_000_000
        assertTrue(budget.accept("recover","a@b.co"))
    }

    @Test fun recoveryRequiresFreshProofAndDoesNotReturnCredentials() = testApplication {
        val config = SupabaseConfig("https://example.invalid","local")
        var used = false
        val provider = object : SupabaseAuthClient(config) {
            override suspend fun recover(request: Recovery): Result<Unit> {
                if (used || request.code != "12345678") return Result.failure(AuthFailure(AuthIssue.INVALID))
                used = true
                return Result.success(Unit)
            }
        }
        application {
            install(ContentNegotiation) { json() }
            configureSecurity(config)
            routing { authRoutes(provider) }
        }
        suspend fun send(code: String, password: String = "valid-test-password1") =
            client.post("/api/v1/auth/recover/complete") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"test@example.invalid","code":"$code","password":"$password"}""")
            }
        assertEquals(400,send("12345678","short").status.value)
        assertEquals(400,send("123456").status.value)
        val success = send("12345678")
        assertEquals(204,success.status.value)
        assertEquals("",success.bodyAsText())
        assertEquals("no-store",success.headers[HttpHeaders.CacheControl])
        assertEquals(400,send("12345678").status.value)
    }
}
