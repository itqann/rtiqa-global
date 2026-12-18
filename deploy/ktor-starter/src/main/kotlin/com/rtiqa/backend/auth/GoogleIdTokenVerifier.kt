package com.rtiqa.backend.auth

import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

/** Uses the existing Auth0 JWT/JWKS dependencies. No tokeninfo call or unverified claims. */
internal class GoogleIdTokenVerifier(private val webClientId: String) : GoogleClaimsVerifier {
    private val keys = JwkProviderBuilder(URL("https://www.googleapis.com/oauth2/v3/certs"))
        .cached(10, 10, TimeUnit.MINUTES)
        .timeouts(3000, 4000)
        .rateLimited(10, 1, TimeUnit.MINUTES)
        .build()

    override suspend fun verify(idToken: String): VerifiedGoogleClaims? = withContext(Dispatchers.IO) {
        try {
            val decoded = JWT.decode(idToken)
            if (decoded.algorithm != "RS256") return@withContext null
            val kid = decoded.keyId?.takeIf { it.isNotBlank() && it.length <= 256 } ?: return@withContext null
            val jwk = keys.get(kid)
            if (jwk.algorithm != null && jwk.algorithm != "RS256") return@withContext null
            val key = jwk.publicKey as? RSAPublicKey ?: return@withContext null
            val jwt = JWT.require(Algorithm.RSA256(key, null))
                .withIssuer("https://accounts.google.com", "accounts.google.com")
                .withAudience(webClientId)
                .acceptLeeway(3)
                .build()
                .verify(decoded)
            VerifiedGoogleClaims(
                issuer = jwt.issuer, audience = jwt.audience.orEmpty(),
                authorizedParty = jwt.getClaim("azp").asString(), subject = jwt.subject,
                email = jwt.getClaim("email").asString(), emailVerified = jwt.getClaim("email_verified").asBoolean() == true,
                hostedDomain = jwt.getClaim("hd").asString(), issuedAt = jwt.issuedAt?.time?.div(1000),
                expiresAt = jwt.expiresAt?.time?.div(1000), nonce = jwt.getClaim("nonce").asString()
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Never log or return provider token, user identifiers, or exception bodies.
            null
        }
    }
}
