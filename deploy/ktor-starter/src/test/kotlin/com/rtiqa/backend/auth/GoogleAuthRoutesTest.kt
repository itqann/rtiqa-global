package com.rtiqa.backend.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.rtiqa.backend.config.SupabaseConfig
import com.rtiqa.backend.database.SessionProfile
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GoogleAuthRoutesTest {
    private val config = SupabaseConfig("https://example.invalid", "test")
    private val web = "1234-web.apps.googleusercontent.com"
    private val nonce = "ab".repeat(32)
    private val digest = GoogleNonce.hash(nonce)
    private val clock = 1_800_000_000L

    private class Store : GoogleChallengeStore, GoogleExchangePermits {
        val challenges = mutableSetOf<String>()
        var prepared = 0
        var discarded = 0
        var allowed = true
        override suspend fun insert(digest: String, expiresAt: Long) = challenges.add(digest)
        override suspend fun consume(digest: String, now: Long) = challenges.remove(digest)
        override suspend fun prepare(identity: GoogleIdentity, digest: String): Boolean {
            prepared++
            return allowed
        }
        override suspend fun discard(digest: String) { discarded++ }
    }

    private fun ApplicationTestBuilder.setup(provider: SupabaseAuthClient, service: GoogleSignInResolver?,
        validate: Boolean = true, started: () -> Unit = {}) {
        application {
            install(ContentNegotiation) { json() }
            configureSecurity(config)
            routing {
                authRoutes(provider, { _, _, name -> started(); SessionProfile(null, name, 1, 0) },
                    service, { validate })
            }
            environment.monitor.subscribe(ApplicationStopped) { provider.close() }
        }
    }

    private fun service(provider: SupabaseAuthClient, store: Store) = GoogleSignInService(web,
        GoogleSignInGuard(GoogleIdentityPolicy(web), {
            VerifiedGoogleClaims("https://accounts.google.com", listOf(web), web, "subject",
                "learner@gmail.com", true, null, clock - 1, clock + 3600, digest)
        }, store, { clock }), store, provider)

    private fun grant(marker: String? = digest, email: String = "learner@gmail.com"): SupabaseTokenResponse {
        val jwt = JWT.create().withSubject("user")
        if (marker != null) jwt.withClaim("rtiqa_google_session", marker)
        // Route tests inject a grant verifier; these are synthetic tokens, not production credentials.
        return SupabaseTokenResponse(jwt.sign(Algorithm.HMAC256("test-only")), "bearer", 3600,
            "test-refresh", SupabaseUser("user", email, email_confirmed_at = "2026-01-01T00:00:00Z"))
    }

    private suspend fun ApplicationTestBuilder.googleLogin(raw: String = nonce) =
        client.post("/api/v1/auth/google") {
            contentType(ContentType.Application.Json)
            setBody("""{"id_token":"${"a".repeat(128)}","nonce":"$raw"}""")
        }

    @Test fun disabledByDefaultAndPasswordPathRemainsAvailable() = testApplication {
        val provider = object : SupabaseAuthClient(config) {
            override suspend fun login(request: LoginRequest) = Result.success(grant(email = request.email))
        }
        setup(provider, null)
        val response = client.get("/api/v1/auth/google/config")
        assertEquals("false", Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("enabled").jsonPrimitive.content)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(503, client.post("/api/v1/auth/google/challenge").status.value)
        assertEquals(503, googleLogin().status.value)
        assertEquals(200, client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"learner@gmail.com","password":"test-password"}""")
        }.status.value)
    }

    @Test fun verifiedGrantUsesOneChallengeAndTheExistingProfilePath() = testApplication {
        val store = Store()
        store.challenges.add(digest)
        var exchanged = 0
        var started = 0
        val provider = object : SupabaseAuthClient(config) {
            override suspend fun loginWithGoogle(idToken: String, nonce: String): Result<SupabaseTokenResponse> {
                exchanged++
                assertEquals(this@GoogleAuthRoutesTest.nonce, nonce)
                return Result.success(grant())
            }
        }
        setup(provider, service(provider, store), started = { started++ })
        val challenge = client.post("/api/v1/auth/google/challenge")
        assertEquals(200, challenge.status.value)
        assertEquals("no-store", challenge.headers[HttpHeaders.CacheControl])
        val challengeBody = Json.parseToJsonElement(challenge.bodyAsText()).jsonObject
        assertEquals(web, challengeBody.getValue("web_client_id").jsonPrimitive.content)
        assertTrue(GoogleNonce.valid(challengeBody.getValue("nonce").jsonPrimitive.content))
        val success = googleLogin()
        assertEquals(200, success.status.value)
        assertEquals("no-store", success.headers[HttpHeaders.CacheControl])
        assertTrue(success.bodyAsText().contains("test-refresh"))
        assertEquals(401, googleLogin().status.value)
        assertEquals(400, googleLogin("bad").status.value)
        assertEquals(1, exchanged)
        assertEquals(1, started)
        assertEquals(1, store.prepared)
        assertEquals(1, store.discarded)
    }

    @Test fun missingHookMarkerAndCrossAccountGrantAreRevoked() = testApplication {
        val store = Store()
        var response = grant(marker = null)
        var revoked = 0
        var started = 0
        val provider = object : SupabaseAuthClient(config) {
            override suspend fun loginWithGoogle(idToken: String, nonce: String) = Result.success(response)
            override suspend fun logout(token: String) = Result.success(Unit).also { revoked++ }
        }
        setup(provider, service(provider, store), started = { started++ })
        for (candidate in listOf(grant(marker = null), grant(marker = "bc".repeat(32)),
            grant(email = "other@gmail.com"))) {
            response = candidate
            store.challenges.add(digest)
            val denied = googleLogin()
            assertEquals(401, denied.status.value)
            assertFalse(denied.bodyAsText().contains("test-refresh"))
        }
        assertEquals(3, revoked)
        assertEquals(0, started)
    }

    @Test fun capabilityFollowsApprovedConfigurationAndProviderWithoutRestart() = testApplication {
        val provider = object : SupabaseAuthClient(config) {
            override suspend fun login(request: LoginRequest) = Result.success(grant(email = request.email))
        }
        var configured: GoogleOAuthClients? = null
        var providerEnabled = false
        var probeFails = false
        var tick = 0L
        var builds = 0
        val store = Store()
        val clients = GoogleOAuthClients(web, setOf("1234-android.apps.googleusercontent.com"))
        val resolver = ConfiguredGoogleSignIn(
            configuration = { if (probeFails) error("unavailable") else configured },
            providerEnabled = { providerEnabled },
            build = { builds++; service(provider, store) },
            clock = { tick }
        )
        setup(provider, resolver)
        suspend fun available() = Json.parseToJsonElement(client.get("/api/v1/auth/google/config")
            .bodyAsText()).jsonObject.getValue("enabled").jsonPrimitive.content.toBooleanStrict()
        assertFalse(available())
        configured = clients
        tick += 11_000_000_000L
        assertFalse(available())
        providerEnabled = true
        tick += 11_000_000_000L
        assertTrue(available())
        assertEquals(200, client.post("/api/v1/auth/google/challenge").status.value)
        assertEquals(1, builds)
        tick += 11_000_000_000L
        assertTrue(available())
        assertEquals(1, builds)
        providerEnabled = false
        tick += 11_000_000_000L
        assertFalse(available())
        assertEquals(503, client.post("/api/v1/auth/google/challenge").status.value)
        providerEnabled = true
        probeFails = true
        tick += 11_000_000_000L
        assertFalse(available())
        // A broken Google configuration never makes the password path unavailable.
        assertEquals(200, client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"learner@gmail.com","password":"test-password"}""")
        }.status.value)
        probeFails = false
        tick += 11_000_000_000L
        assertTrue(available())
        assertEquals(1, builds)
        configured = null
        tick += 11_000_000_000L
        assertFalse(available())
    }

    @Test fun directOAuthJwtNeedsTheHookClaim() {
        fun token(method: String, marker: String? = null): com.auth0.jwt.interfaces.DecodedJWT {
            val jwt = JWT.create().withClaim("amr", listOf(mapOf("method" to method)))
            if (marker != null) jwt.withClaim("rtiqa_google_session", marker)
            return JWT.decode(jwt.sign(Algorithm.HMAC256("test-only")))
        }
        assertTrue(googleSessionAllowed(token("password")))
        assertFalse(googleSessionAllowed(token("oauth")))
        assertFalse(googleSessionAllowed(token("oauth", "wrong")))
        assertTrue(googleSessionAllowed(token("oauth", digest)))
    }
}
