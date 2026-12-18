package com.rtiqa.backend.auth

import com.rtiqa.backend.database.DatabaseFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

internal fun interface GoogleSignInResolver {
    suspend fun resolve(): GoogleSignInService?
}

internal data class GoogleOAuthClients(val web: String, val android: Set<String>) {
    init {
        require(android.isNotEmpty() && android.size <= 16 && web !in android)
        // The existing policy validates the complete OAuth client-ID allowlist.
        GoogleIdentityPolicy(web, android)
    }
}

/** Cache only readiness and public OAuth client IDs, never a user credential.
 * Limit the provider/DB probes on the public capability endpoint. Missing config,
 * schema, provider or hook evidence fails closed and is rechecked without a deploy.
 */
internal class ConfiguredGoogleSignIn(
    private val configuration: suspend () -> GoogleOAuthClients?,
    private val providerEnabled: suspend () -> Boolean,
    private val build: (GoogleOAuthClients) -> GoogleSignInService,
    private val clock: () -> Long = System::nanoTime
) : GoogleSignInResolver {
    private val mutex = Mutex()
    private var lastCheck: Long? = null
    private var resolved: GoogleSignInService? = null
    private var previous: GoogleOAuthClients? = null
    private var previousService: GoogleSignInService? = null

    override suspend fun resolve(): GoogleSignInService? = mutex.withLock {
        val now = clock()
        val checked = lastCheck
        if (checked != null && now - checked in 0L until 10_000_000_000L) return@withLock resolved
        resolved = try {
            val clients = configuration()
            if (clients == null || !providerEnabled()) null
            else if (clients == previous) previousService ?: build(clients).also { previousService = it }
            else build(clients).also { previous = clients; previousService = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        lastCheck = clock()
        resolved
    }
}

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

    /** Persistent operator-approved public IDs survive the existing Cloud Run deploy
     * command, which intentionally resets the service's environment variables.
     */
    suspend fun configuration(): GoogleOAuthClients? = DatabaseFactory.scoped(null) { conn ->
        conn.prepareStatement("SELECT web_client_id,android_client_ids FROM rtiqa_google_auth.ready_configuration()").use { stmt ->
            stmt.executeQuery().use { rows ->
                if (!rows.next()) null else {
                    val array = rows.getArray(2)
                    try {
                        val ids = (array.array as Array<*>).map { it as String }.toSet()
                        GoogleOAuthClients(rows.getString(1), ids)
                    } finally { array.free() }
                }
            }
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
) : GoogleSignInResolver {
    override suspend fun resolve() = this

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
        /** No separate enable switch: the capability follows approved persistent OAuth
         * client configuration, actual hook evidence and the live provider settings.
         */
        fun configured(auth: SupabaseAuthClient): GoogleSignInResolver {
            val store = PostgresGoogleAuthStore()
            return ConfiguredGoogleSignIn(store::configuration, auth::googleProviderEnabled, { clients ->
                val policy = GoogleIdentityPolicy(clients.web, clients.android)
                GoogleSignInService(clients.web, GoogleSignInGuard(policy, GoogleIdTokenVerifier(clients.web), store), store, auth)
            })
        }
    }
}
