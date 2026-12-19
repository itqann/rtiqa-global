package com.rtiqa.backend.auth

import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.interfaces.DecodedJWT
import com.auth0.jwt.interfaces.JWTVerifier
import com.rtiqa.backend.config.SupabaseConfig
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import com.rtiqa.backend.database.DatabaseFactory
import java.net.URL
import java.util.UUID
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

fun Application.configureSecurity(config: SupabaseConfig): JWTVerifier {
    val jwtAudience = "authenticated"
    val baseUrl = config.url.trimEnd('/')
    val jwtIssuer = "$baseUrl/auth/v1"
    val jwksUrl = "$jwtIssuer/.well-known/jwks.json"

    // In-memory cache for JWKS to avoid fetching on every request.
    // Handles key rotation natively by fetching new key if kid is missing.
    val jwkProvider = JwkProviderBuilder(URL(jwksUrl))
        .cached(10, 10, TimeUnit.MINUTES)
        .timeouts(3000, 4000)
        .rateLimited(10, 1, TimeUnit.MINUTES)
        .build()

    val customVerifier = createCustomVerifier(jwkProvider, jwtIssuer, jwtAudience)

    install(Authentication) {
        jwt("auth-jwt") {
            verifier(customVerifier)

            validate { credential ->
                // Ensure the issuer and audience are correct (double check post-verification)
                if (credential.payload.audience.contains(jwtAudience) && credential.payload.issuer == jwtIssuer &&
                    isUUID(credential.payload.subject) && credential.payload.expiresAt != null &&
                    credential.payload.getClaim("role").asString() == "authenticated" &&
                    credential.payload.getClaim("is_anonymous").asBoolean() != true &&
                    googleSessionAllowed(credential.payload) &&
                    liveSession(credential.payload.subject, credential.payload.getClaim("session_id").asString())) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
            }

            challenge { defaultScheme, realm ->
                call.respondText(
                    """{"status":401,"message":"Token is not valid, expired, or has invalid signature"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.Unauthorized
                )
            }
        }
    }
    return customVerifier
}

internal suspend fun validateSessionGrant(verifier: JWTVerifier, grant: SupabaseTokenResponse): Boolean {
    val jwt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { verifier.verify(grant.access_token) }
    return jwt.subject == grant.user.id && isUUID(jwt.subject) &&
        jwt.getClaim("email").asString()?.equals(grant.user.email, true) == true &&
        jwt.getClaim("role").asString() == "authenticated" && jwt.getClaim("is_anonymous").asBoolean() != true &&
        googleSessionAllowed(jwt) &&
        liveSession(jwt.subject, jwt.getClaim("session_id").asString())
}

/** The custom access token hook signs this top-level claim only after a verified exchange.
 * Reject direct OAuth grants, including refreshed grants, if they did not pass that boundary.
 */
internal fun googleSessionAllowed(jwt: com.auth0.jwt.interfaces.Payload): Boolean {
    val methods = try {
        jwt.getClaim("amr").asList(Map::class.java).orEmpty().mapNotNull { it["method"] as? String }
    } catch (_: Exception) { return false }
    if ("oauth" in methods || "oauth_provider/authorization_code" in methods) {
        return GoogleNonce.valid(jwt.getClaim("rtiqa_google_session").asString().orEmpty())
    }
    if (methods.isEmpty() && jwt.getClaim("app_metadata").asMap()?.get("provider") == "google") return false
    return true
}

internal fun createCustomVerifier(
    jwkProvider: com.auth0.jwk.JwkProvider,
    jwtIssuer: String,
    jwtAudience: String
): JWTVerifier {
    // Explicit allowlist of supported asymmetric algorithms
    val allowedAlgorithms = setOf("RS256", "ES256")

    return object : JWTVerifier {
        override fun verify(token: String?): DecodedJWT {
            if (token == null) throw Exception("Token is null")
            val decoded = JWT.decode(token)
            return verify(decoded)
        }

        override fun verify(jwt: DecodedJWT?): DecodedJWT {
            if (jwt == null) throw Exception("JWT is null")

            val jwtAlg = jwt.algorithm
            val kid = jwt.keyId ?: throw Exception("Missing kid in JWT")

            // 1. Explicit allowlist check
            if (jwtAlg !in allowedAlgorithms) {
                throw Exception("Unsupported JWT algorithm: $jwtAlg")
            }

            // 2. Fetch JWK (handles unknown kid by refreshing cache)
            val jwk = jwkProvider.get(kid)
            val jwkAlg = jwk.algorithm

            // 3. Consistency check: JWT alg must match JWK alg (if JWK specifies one)
            if (jwkAlg != null && jwkAlg != jwtAlg) {
                throw Exception("JWT algorithm ($jwtAlg) does not match JWK algorithm ($jwkAlg)")
            }

            // 4. Construct verification algorithm, strictly checking public key types
            val algorithm = when (jwtAlg) {
                "RS256" -> {
                    val publicKey = jwk.publicKey as? RSAPublicKey
                        ?: throw Exception("Invalid key type: RS256 requires RSA public key")
                    Algorithm.RSA256(publicKey, null)
                }
                "ES256" -> {
                    val publicKey = jwk.publicKey as? ECPublicKey
                        ?: throw Exception("Invalid key type: ES256 requires EC public key")
                    Algorithm.ECDSA256(publicKey, null)
                }
                else -> throw Exception("Algorithm $jwtAlg not explicitly supported")
            }

            // 5. Cryptographic verification, issuer, audience, and expiration
            val verifier = JWT.require(algorithm)
                .withIssuer(jwtIssuer)
                .withAudience(jwtAudience)
                .acceptLeeway(3)
                .build()

            requireNotNull(jwt.expiresAt) { "Missing expiration" }
            return verifier.verify(jwt)
        }
    }
}

private suspend fun liveSession(subject: String, session: String?): Boolean {
    if (!isUUID(session)) return false
    return DatabaseFactory.scoped(UUID.fromString(subject)) { conn ->
        conn.prepareStatement("SELECT mobile.live_session(?)").use { stmt ->
            stmt.setObject(1, UUID.fromString(session))
            stmt.executeQuery().use { it.next() && it.getBoolean(1) }
        }
    }
}
