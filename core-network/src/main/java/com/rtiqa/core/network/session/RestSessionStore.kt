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
        private const val KEY_AUTH_TOKEN = "rtiqa_rest_auth_token"
        private const val KEY_ACTIVE_ORG_ID = "rtiqa_rest_org_id"
        private const val KEY_SESSION_ID = "rtiqa_rest_session_id"
    }
    override fun saveSession(token: String, organizationId: String?) {
        securityManager.putEncryptedString(KEY_AUTH_TOKEN, token)
        if (organizationId != null) securityManager.putEncryptedString(KEY_ACTIVE_ORG_ID, organizationId)
        else securityManager.removeKey(KEY_ACTIVE_ORG_ID)
    }
    override fun getSessionToken(): String? {
        val token = securityManager.getEncryptedString(KEY_AUTH_TOKEN)
        return token?.takeIf { currentAccessToken(it, System.currentTimeMillis() / 1000L) }
    }
    override fun getActiveOrganizationId(): String? {
        val orgId = securityManager.getEncryptedString(KEY_ACTIVE_ORG_ID)
        return if (orgId.isNullOrBlank()) null else orgId
    }
    override fun updateActiveOrganizationId(organizationId: String?) {
        if (organizationId != null) securityManager.putEncryptedString(KEY_ACTIVE_ORG_ID, organizationId)
        else securityManager.removeKey(KEY_ACTIVE_ORG_ID)
    }

    override fun generateAndSaveSessionId(): String {
        val newSessionId = java.util.UUID.randomUUID().toString()
        securityManager.putEncryptedString(KEY_SESSION_ID, newSessionId)
        return newSessionId
    }

    override fun getSessionId(): String? {
        val sessionId = securityManager.getEncryptedString(KEY_SESSION_ID)
        return if (sessionId.isNullOrBlank()) null else sessionId
    }

    override fun clearSession() {
        securityManager.removeKey(KEY_AUTH_TOKEN)
        securityManager.removeKey(KEY_ACTIVE_ORG_ID)
        securityManager.removeKey(KEY_SESSION_ID)
    }
}

// Local expiry is only a cache boundary. Ktor verifies signature, issuer and live session.
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal fun currentAccessToken(token: String, now: Long): Boolean = runCatching {
    val parts = token.split('.')
    require(parts.size == 3 && parts.none { it.isBlank() })
    val payload = kotlin.io.encoding.Base64.UrlSafe.decode(parts[1].let {
        it.padEnd((it.length + 3) / 4 * 4, '=')
    }).decodeToString()
    val claims = com.squareup.moshi.Moshi.Builder().build().adapter(Map::class.java).fromJson(payload)
    val expiry = (claims?.get("exp") as Number).toLong()
    expiry > now && expiry - now <= 86400
}.getOrDefault(false)
