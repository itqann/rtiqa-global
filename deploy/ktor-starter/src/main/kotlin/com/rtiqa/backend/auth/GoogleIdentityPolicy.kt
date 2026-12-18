package com.rtiqa.backend.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.nio.charset.StandardCharsets

/** Only a verifier of Google's signed ID tokens may construct these claims in production. */
internal data class VerifiedGoogleClaims(
    val issuer: String?,
    val audience: List<String>,
    val authorizedParty: String?,
    val subject: String?,
    val email: String?,
    val emailVerified: Boolean,
    val hostedDomain: String?,
    val issuedAt: Long?,
    val expiresAt: Long?,
    val nonce: String?
) { override fun toString() = "VerifiedGoogleClaims(redacted)" }

internal data class GoogleIdentity(val subject: String, val email: String) {
    override fun toString() = "GoogleIdentity(redacted)"
}

internal object GoogleNonce {
    private val random = SecureRandom()
    private val hex = "0123456789abcdef"
    private val format = Regex("[0-9a-f]{64}")

    private fun encode(bytes: ByteArray) = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 255
            append(hex[value ushr 4])
            append(hex[value and 15])
        }
    }

    fun generate(): String = encode(ByteArray(32).also(random::nextBytes))
    fun valid(value: String) = format.matches(value)
    fun hash(raw: String): String {
        require(valid(raw)) { "Invalid challenge format" }
        return encode(MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.US_ASCII)))
    }

    fun matches(raw: String, signedNonce: String?): Boolean =
        valid(raw) && signedNonce != null && valid(signedNonce) && MessageDigest.isEqual(
            hash(raw).toByteArray(StandardCharsets.US_ASCII), signedNonce.toByteArray(StandardCharsets.US_ASCII)
        )
}

/** Restrict automatic identity matching to email addresses for which Google is authoritative.
 * The account subject, not a client-supplied email/name/tenant/role, is the external identity.
 * A third-party email address or Workspace alias requires a separately reviewed linking flow.
 */
internal class GoogleIdentityPolicy(
    private val webClientId: String,
    private val androidClientIds: Set<String> = emptySet()
) {
    private val clientIdFormat = Regex("[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com")
    init {
        require(clientIdFormat.matches(webClientId) && androidClientIds.all(clientIdFormat::matches)) {
            "Invalid Google OAuth client configuration"
        }
    }

    fun validate(claims: VerifiedGoogleClaims, rawNonce: String, now: Long): GoogleIdentity? {
        if (now <= 0 || claims.issuer !in setOf("https://accounts.google.com", "accounts.google.com") ||
            claims.audience != listOf(webClientId) ||
            (claims.authorizedParty != null && claims.authorizedParty != webClientId &&
                claims.authorizedParty !in androidClientIds) ||
            !claims.emailVerified || !GoogleNonce.matches(rawNonce, claims.nonce)) return null

        val subject = claims.subject ?: return null
        if (subject.isBlank() || subject.length > 255 || subject.any { it.isWhitespace() || it.isISOControl() }) return null
        val issued = claims.issuedAt ?: return null
        val expires = claims.expiresAt ?: return null
        if (issued <= 0 || issued > now + 30 || issued < now - 300 || expires <= now ||
            expires <= issued || expires - issued > 7200) return null

        val email = claims.email ?: return null
        if (email.length !in 3..254 || email.any { it.isWhitespace() || it.isISOControl() }) return null
        val parts = email.split('@')
        if (parts.size != 2 || parts[0].length !in 1..64 || parts[1].isEmpty()) return null
        val domain = parts[1]
        // Conservative policy: do not automatically link third-party emails or aliases.
        if (!domain.equals("gmail.com", ignoreCase = true) &&
            !domain.equals(claims.hostedDomain, ignoreCase = true)) return null
        if (!domain.contains('.') || domain.startsWith('.') || domain.endsWith('.')) return null
        return GoogleIdentity(subject, email)
    }
}

/** Production implementation must use an atomic, shared store, not instance-local memory.
 * Store only the digest. consume() must remove/mark it in the same transaction that checks expiry;
 * a missing, expired, previously consumed challenge or unavailable store must not authorize login.
 */
internal interface GoogleChallengeStore {
    suspend fun insert(digest: String, expiresAt: Long): Boolean
    suspend fun consume(digest: String, now: Long): Boolean
}

internal data class GoogleChallenge(val nonce: String, val expiresAt: Long) {
    override fun toString() = "GoogleChallenge(redacted)"
}

internal fun interface GoogleClaimsVerifier {
    suspend fun verify(idToken: String): VerifiedGoogleClaims?
}

/** Security boundary for a future native sign-in route. No account/session is issued here. */
internal class GoogleSignInGuard(
    private val policy: GoogleIdentityPolicy,
    private val verifier: GoogleClaimsVerifier,
    private val challenges: GoogleChallengeStore,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    suspend fun challenge(): GoogleChallenge? {
        val nonce = GoogleNonce.generate()
        val expires = clock() + 300
        if (!challenges.insert(GoogleNonce.hash(nonce), expires)) return null
        return GoogleChallenge(nonce, expires)
    }

    suspend fun verifyAndConsume(idToken: String, rawNonce: String): GoogleIdentity? {
        if (idToken.length !in 64..6144 || idToken.any { it.isWhitespace() || it.isISOControl() } ||
            !GoogleNonce.valid(rawNonce)) return null
        val claims = verifier.verify(idToken) ?: return null
        val now = clock()
        val identity = policy.validate(claims, rawNonce, now) ?: return null
        return identity.takeIf { challenges.consume(GoogleNonce.hash(rawNonce), now) }
    }
}
