package com.rtiqa.backend.auth

import com.rtiqa.backend.database.DatabaseFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
internal data class GoogleLoginRequest(val id_token: String, val nonce: String) {
    override fun toString() = "GoogleLoginRequest(redacted)"
}

@Serializable
internal data class GoogleChallengeResponse(val nonce: String, val expires_at: Long, val web_client_id: String) {
    override fun toString() = "GoogleChallengeResponse(redacted)"
}

@Serializable
internal data class GoogleAvailability(val enabled: Boolean)

internal interface GoogleExchangePermits {
    suspend fun prepare(identity: GoogleIdentity, digest: String): Boolean
    suspend fun discard(digest: String)
}

/** The shared database serializes challenge consumption and authorizes the provider hook.
 * Neither a client-supplied identity nor an instance-local cache can authorize an exchange.
 */
internal class PostgresGoogleAuthStore : GoogleChallengeStore, GoogleExchangePermits {
    private suspend fun boolean(sql: String, bind: (java.sql.PreparedStatement) -> Unit): Boolean =
        DatabaseFactory.scoped(null) { conn ->
            conn.prepareStatement(sql).use { stmt ->
                bind(stmt)
                stmt.executeQuery().use { rows -> rows.next() && rows.getBoolean(1) }
            }
        }

    override suspend fun insert(digest: String, expiresAt: Long) =
        boolean("SELECT rtiqa_google_auth.issue_challenge(?,?)") {
            it.setString(1, digest); it.setLong(2, expiresAt)
        }

    override suspend fun consume(digest: String, now: Long) =
        boolean("SELECT rtiqa_google_auth.consume_challenge(?)") { it.setString(1, digest) }

    override suspend fun prepare(identity: GoogleIdentity, digest: String) =
        boolean("SELECT rtiqa_google_auth.prepare_exchange(?,?,?)") {
            it.setString(1, identity.subject); it.setString(2, identity.email); it.setString(3, digest)
        }

    override suspend fun discard(digest: String) {
        boolean("SELECT rtiqa_google_auth.discard_exchange(?)") { it.setString(1, digest) }
    }
}

internal data class GoogleGrant(
    val result: Result<SupabaseTokenResponse>, val email: String? = null, val digest: String? = null
) { override fun toString() = "GoogleGrant(redacted)" }

internal class GoogleSignInService(
    private val webClientId: String,
    private val guard: GoogleSignInGuard,
    private val permits: GoogleExchangePermits,
    private val auth: SupabaseAuthClient
) {
    suspend fun challenge(): GoogleChallengeResponse? =
        guard.challenge()?.let { GoogleChallengeResponse(it.nonce, it.expiresAt, webClientId) }

    suspend fun login(request: GoogleLoginRequest): GoogleGrant {
        val identity = guard.verifyAndConsume(request.id_token, request.nonce)
            ?: return rejected()
        val digest = GoogleNonce.hash(request.nonce)
        if (!permits.prepare(identity, digest)) return rejected()
        return try {
            GoogleGrant(auth.loginWithGoogle(request.id_token, request.nonce), identity.email, digest)
        } finally {
            // The permit is short-lived and is also consumed by the provider hook on success.
            withContext(NonCancellable) {
                try { permits.discard(digest) } catch (_: Exception) { /* expires automatically */ }
            }
        }
    }

    private fun rejected() = GoogleGrant(Result.failure(AuthFailure(AuthIssue.INVALID)))

    companion object {
        /** Disabled unless the operator has installed and tested the provider hook and signing configuration. */
        fun fromEnvironment(auth: SupabaseAuthClient): GoogleSignInService? {
            if (System.getenv("GOOGLE_SIGN_IN_ENABLED") != "true") return null
            val web = System.getenv("GOOGLE_WEB_CLIENT_ID")?.trim().orEmpty()
            val android = System.getenv("GOOGLE_ANDROID_CLIENT_IDS").orEmpty()
                .split(',').map(String::trim).filter(String::isNotEmpty).toSet()
            if (android.isEmpty() || web in android) return null
            val policy = try { GoogleIdentityPolicy(web, android) }
                catch (_: IllegalArgumentException) { return null }
            val store = PostgresGoogleAuthStore()
            return GoogleSignInService(web, GoogleSignInGuard(policy, GoogleIdTokenVerifier(web), store), store, auth)
        }
    }
}
