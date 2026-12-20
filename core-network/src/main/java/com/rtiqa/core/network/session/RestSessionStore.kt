package com.rtiqa.core.network.session
import com.rtiqa.core.security.SecurityManager
interface RestSessionStore {
    fun saveSession(token: String, organizationId: String?)
    fun getSessionToken(): String?
    fun getActiveOrganizationId(): String?
    fun updateActiveOrganizationId(organizationId: String?)
    fun generateAndSaveSessionId(): String
    fun getSessionId(): String?
    fun clearSession()
}
class RestSessionStoreImpl(private val securityManager: SecurityManager) : RestSessionStore {
    companion object {
        const val TUTOR_PROGRESS_KEY = "rtiqa_tutor_session_progress_v1"
        const val TUTOR_HISTORY_KEY = "rtiqa_tutor_history_v1"
        private const val KEY_AUTH_TOKEN = "rtiqa_rest_auth_token"
        private const val KEY_ACTIVE_ORG_ID = "rtiqa_rest_org_id"
        private const val KEY_REFRESH = "rtiqa_refresh_token"
        private const val KEY_SESSION_ID = "rtiqa_rest_session_id"
    }
    @Synchronized
    fun install(token: String, refresh: String, uid: String, org: String?, sid: String) {
        require(refresh.isNotBlank() && uid.isNotBlank() && sid == grantSessionId(token, uid))
        val entries = mutableMapOf(KEY_AUTH_TOKEN to token, KEY_REFRESH to refresh,
            KEY_SESSION_ID to sid, KEY_ACTIVE_ORG_ID to org, "user_id" to uid)
        if (getSessionId() != sid || getActiveOrganizationId() != org ||
            securityManager.getEncryptedString("user_id") != uid) {
            entries[TUTOR_HISTORY_KEY] = null
            entries[TUTOR_PROGRESS_KEY] = null
        }
        securityManager.replaceEncrypted(entries)
    }

    // A refresh may be needed after expiry. Never rotate a credential from a different owner.
    @Synchronized
    fun matchesOwner(): Boolean {
        val userId = securityManager.getEncryptedString("user_id") ?: return false
        val token = securityManager.getEncryptedString(KEY_AUTH_TOKEN) ?: return false
        val sid = getSessionId() ?: return false
        return userId.isNotBlank() && sid == sessionClaim(token, userId)
    }

    @Synchronized
    fun currentUserId(): String? = getSessionToken()?.let { securityManager.getEncryptedString("user_id") }

    fun refreshToken() = securityManager.getEncryptedString(KEY_REFRESH)
    fun renewSoon() = securityManager.getEncryptedString(KEY_AUTH_TOKEN)?.let {
        !currentAccessToken(it, System.currentTimeMillis() / 1000L + 60)
    } ?: true

    @Synchronized
    override fun saveSession(token: String, organizationId: String?) {
        // Legacy clients may update a tenant only for the already validated session.
        check(token == getSessionToken() && organizationId == getActiveOrganizationId())
    }
    @Synchronized
    override fun getSessionToken(): String? {
        val token = securityManager.getEncryptedString(KEY_AUTH_TOKEN) ?: return null
        return token.takeIf { currentAccessToken(it, System.currentTimeMillis() / 1000L) && matchesOwner() }
    }
    override fun getActiveOrganizationId(): String? {
        val orgId = securityManager.getEncryptedString(KEY_ACTIVE_ORG_ID)
        return if (orgId.isNullOrBlank()) null else orgId
    }
    @Synchronized
    override fun updateActiveOrganizationId(organizationId: String?) {
        if (organizationId != getActiveOrganizationId()) {
            securityManager.replaceEncrypted(mapOf(TUTOR_HISTORY_KEY to null, TUTOR_PROGRESS_KEY to null))
        }
        if (organizationId != null) securityManager.putEncryptedString(KEY_ACTIVE_ORG_ID, organizationId)
        else securityManager.removeKey(KEY_ACTIVE_ORG_ID)
    }

    override fun generateAndSaveSessionId(): String {
        // Only the issuer can choose the session id.
        return checkNotNull(getSessionId())
    }

    override fun getSessionId(): String? {
        val sessionId = securityManager.getEncryptedString(KEY_SESSION_ID)
        return if (sessionId.isNullOrBlank()) null else sessionId
    }

    @Synchronized
    override fun clearSession() {
        securityManager.replaceEncrypted(mapOf(KEY_AUTH_TOKEN to null, KEY_REFRESH to null,
            KEY_ACTIVE_ORG_ID to null, KEY_SESSION_ID to null, "user_id" to null,
            "auth_token" to null, "rtiqa_auth_token" to null, TUTOR_HISTORY_KEY to null, TUTOR_PROGRESS_KEY to null))
    }
}

// Local expiry is only a cache boundary. Ktor verifies signature, issuer and live session.
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
private fun claims(token: String): Map<*, *>? = runCatching {
    val parts = token.split('.')
    require(parts.size == 3 && parts.none { it.isBlank() })
    val payload = kotlin.io.encoding.Base64.UrlSafe.decode(parts[1].let {
        it.padEnd((it.length + 3) / 4 * 4, '=')
    }).decodeToString()
    claimAdapter.fromJson(payload)
}.getOrNull()

private val claimAdapter = com.squareup.moshi.Moshi.Builder().build().adapter(Map::class.java)

internal fun currentAccessToken(token: String, now: Long): Boolean {
    val expiry = (claims(token)?.get("exp") as? Number)?.toLong() ?: return false
    return expiry > now && expiry - now <= 86400
}

fun grantSessionId(token: String, subject: String): String? {
    if (!currentAccessToken(token, System.currentTimeMillis() / 1000L)) return null
    return sessionClaim(token, subject)
}

/** Local consistency check only; the backend verifies the signed claim. */
fun grantGoogleChallengeDigest(token: String): String? =
    (claims(token)?.get("rtiqa_google_session") as? String)?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }

private fun sessionClaim(token: String, subject: String): String? {
    val data = claims(token) ?: return null
    if (data["sub"] != subject || data["is_anonymous"] == true) return null
    return (data["session_id"] as? String)?.takeIf { id ->
        runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false)
    }
}
