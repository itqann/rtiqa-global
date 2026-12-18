package com.rtiqa.backend.auth

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.ConcurrentHashMap

/** Shared cases for the ordinary Ktor unit suite and a dependency-light local test run. */
internal object GoogleIdentityPolicyCases {
    private const val web = "1234-web.apps.googleusercontent.com"
    private const val android = "1234-android.apps.googleusercontent.com"
    private const val now = 1_800_000_000L
    private val raw = "ab".repeat(32)
    private val policy = GoogleIdentityPolicy(web, setOf(android))
    private val good = VerifiedGoogleClaims("https://accounts.google.com", listOf(web), android,
        "google-subject", "learner@gmail.com", true, null, now - 5, now + 3595, GoogleNonce.hash(raw))

    private class FakeStore : GoogleChallengeStore {
        private val entries = ConcurrentHashMap<String, Long>()
        override suspend fun insert(digest: String, expiresAt: Long) = entries.putIfAbsent(digest, expiresAt) == null
        override suspend fun consume(digest: String, now: Long) = (entries.remove(digest) ?: 0L) > now
    }

    private fun reject(claims: VerifiedGoogleClaims) { check(policy.validate(claims, raw, now) == null) }
    val cases: List<Pair<String, () -> Unit>> = listOf(
        "Google-owned Gmail" to { check(policy.validate(good, raw, now)?.subject == "google-subject") },
        "Google Workspace with matching domain" to { check(policy.validate(good.copy(email = "learner@school.example", hostedDomain = "school.example"), raw, now) != null) },
        "wrong issuer" to { reject(good.copy(issuer = "https://example.invalid")) },
        "wrong audience" to { reject(good.copy(audience = listOf("wrong"))) },
        "multiple audiences" to { reject(good.copy(audience = listOf(web, "other"))) },
        "unapproved authorized party" to { reject(good.copy(authorizedParty = "other")) },
        "unverified email" to { reject(good.copy(emailVerified = false)) },
        "non-authoritative third-party email" to { reject(good.copy(email = "learner@example.invalid")) },
        "Workspace domain mismatch" to { reject(good.copy(email = "learner@other.example", hostedDomain = "school.example")) },
        "empty provider subject" to { reject(good.copy(subject = "")) },
        "malformed email" to { reject(good.copy(email = "learner@other@gmail.com")) },
        "expired token" to { reject(good.copy(expiresAt = now)) },
        "missing expiry" to { reject(good.copy(expiresAt = null)) },
        "stale token" to { reject(good.copy(issuedAt = now - 301)) },
        "future token" to { reject(good.copy(issuedAt = now + 31)) },
        "missing nonce" to { reject(good.copy(nonce = null)) },
        "wrong nonce" to { reject(good.copy(nonce = GoogleNonce.hash("cd".repeat(32)))) },
        "malformed raw nonce" to { check(policy.validate(good, "bad", now) == null) },
        "random nonce generation" to {
            val values = List(100) { GoogleNonce.generate() }
            check(values.all(GoogleNonce::valid) && values.toSet().size == 100)
        },
        "unissued nonce rejected" to { runBlocking {
            val guard = GoogleSignInGuard(policy, { good }, FakeStore(), { now })
            check(guard.verifyAndConsume("a".repeat(128), raw) == null)
        } },
        "expired challenge rejected" to { runBlocking {
            val store = FakeStore()
            store.insert(GoogleNonce.hash(raw), now)
            val guard = GoogleSignInGuard(policy, { good }, store, { now })
            check(guard.verifyAndConsume("a".repeat(128), raw) == null)
        } },
        "one-time challenge and concurrent attempts" to { runBlocking {
            val store = FakeStore()
            store.insert(GoogleNonce.hash(raw), now + 300)
            val guard = GoogleSignInGuard(policy, { good }, store, { now })
            val results = List(16) { async(Dispatchers.Default) { guard.verifyAndConsume("a".repeat(128), raw) } }.awaitAll()
            check(results.count { it != null } == 1)
        } },
        "invalid token cannot consume valid challenge" to { runBlocking {
            val store = FakeStore()
            store.insert(GoogleNonce.hash(raw), now + 300)
            val invalid = GoogleSignInGuard(policy, { good.copy(emailVerified = false) }, store, { now })
            check(invalid.verifyAndConsume("a".repeat(128), raw) == null)
            val valid = GoogleSignInGuard(policy, { good }, store, { now })
            check(valid.verifyAndConsume("a".repeat(128), raw) != null)
        } },
        "challenge issuance" to { runBlocking {
            var recorded: Pair<String, Long>? = null
            val store = object : GoogleChallengeStore {
                override suspend fun insert(digest: String, expiresAt: Long): Boolean {
                    recorded = digest to expiresAt
                    return true
                }
                override suspend fun consume(digest: String, now: Long) = false
            }
            val guard = GoogleSignInGuard(policy, { null }, store, { now })
            val challenge = checkNotNull(guard.challenge())
            check(recorded == (GoogleNonce.hash(challenge.nonce) to now + 300))
            check(challenge.expiresAt == now + 300 && recorded?.first != challenge.nonce)
        } },
        "sensitive model redaction" to { check(!good.toString().contains(good.email!!)) ; check(!GoogleChallenge(raw, now).toString().contains(raw)) }
    )
}
