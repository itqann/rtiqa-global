package com.rtiqa.core.data.repository

import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.data.mapper.toDomain
import com.rtiqa.core.database.RtiqaDatabase
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.UserProfileEntity
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.repository.GoogleLoginContract
import com.rtiqa.core.domain.repository.GoogleLoginChallenge
import com.rtiqa.core.network.session.grantGoogleChallengeDigest
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.api.*
import com.rtiqa.core.network.interceptor.RestAuthInterceptor
import com.rtiqa.core.network.session.RestSessionStoreImpl
import com.rtiqa.core.network.session.grantSessionId
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AuthRepositoryImpl(
    private val database: RtiqaDatabase,
    private val apiService: RtiqaApiService,
    private val userProfileDao: UserProfileDao,
    private val preferencesDataStore: RtiqaPreferencesDataStore,
    private val securityManager: SecurityManager,
    private val sessionStore: RestSessionStoreImpl,
    private val syncMutex: Mutex,
    private val identity: IdentityApi,
    private val google: GoogleIdentityApi? = null,
    private val clearGoogleCredentialState: suspend () -> Unit = {}
) : AuthRepositoryContract, GoogleLoginContract {
    private val changes = MutableStateFlow(0L)
    private val operations = Mutex()

    override fun observeUserSession(): Flow<UserProfile?> =
        combine(userProfileDao.getUserProfile(), changes) { profile, _ ->
            profile?.takeIf { it.id == getCurrentUserId() }?.toDomain()
        }.distinctUntilChanged()

    private suspend fun <T> safe(block: suspend () -> RtiqaResult<T>): RtiqaResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        RtiqaResult.Error(RtiqaError.NetworkError("unavailable"))
    }

    private fun failure(code: Int): RtiqaResult.Error {
        val reason = when (code) {
            401 -> "credentials"
            403 -> "unconfirmed"
            429 -> "throttled"
            400, 422 -> "invalid"
            else -> "unavailable"
        }
        return if (reason == "unavailable") RtiqaResult.Error(RtiqaError.NetworkError(reason))
        else RtiqaResult.Error(RtiqaError.AuthError(reason, reason))
    }

    override suspend fun login(email: String, pass: String) = safe {
        operations.withLock {
            val response = apiService.login(LoginRequestDto(email.trim(), pass))
            val grant = response.body()
            if (!response.isSuccessful || grant == null) return@withLock failure(response.code())
            if (grant.user?.email?.equals(email.trim(), ignoreCase = true) != true) return@withLock failure(502)
            persist(grant, null)
        }
    }

    override suspend fun googleAvailable(): Boolean = try {
        google?.availability()?.let { it.isSuccessful && it.body()?.enabled == true } == true
    } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    override suspend fun googleChallenge(): RtiqaResult<GoogleLoginChallenge> = safe {
        operations.withLock {
            val client = google ?: return@withLock failure(503)
            val response = client.challenge()
            val body = response.body()
            if (!response.isSuccessful || body == null) return@withLock failure(response.code())
            if (!body.nonce.matches(Regex("[0-9a-f]{64}")) || body.expires_at <= 0 ||
                !body.web_client_id.matches(Regex("[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com")))
                return@withLock failure(502)
            RtiqaResult.Success(GoogleLoginChallenge(body.nonce, body.web_client_id, body.expires_at, changes.value))
        }
    }

    override suspend fun loginWithGoogle(idToken: String, challenge: GoogleLoginChallenge): RtiqaResult<UserProfile> = safe {
        operations.withLock {
            val client = google ?: return@withLock failure(503)
            // A password login, logout or rotation during the account picker invalidates the old attempt.
            if (challenge.sessionRevision != changes.value || !challenge.nonce.matches(Regex("[0-9a-f]{64}")) ||
                idToken.length !in 64..6144 || idToken.any { it.isWhitespace() || it.isISOControl() })
                return@withLock failure(401)
            val response = client.login(GoogleLoginRequestDto(idToken, challenge.nonce))
            val grant = response.body()
            if (!response.isSuccessful || grant == null) return@withLock failure(response.code())
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(challenge.nonce.toByteArray(Charsets.US_ASCII))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            if (grantGoogleChallengeDigest(grant.token) != digest) return@withLock failure(502)
            // Never install Google credentials as app credentials: the same validated Supabase grant,
            // encrypted store, cache cleanup, tenant isolation and refresh path are reused.
            persist(grant, null, challenge.sessionRevision)
        }
    }

    // A successful signup is a pending mailbox confirmation, never a local session.
    override suspend fun register(name: String, email: String, pass: String): RtiqaResult<Unit> = safe {
        val response = apiService.register(RegisterRequestDto(name.trim(), email.trim(), pass))
        val body = response.body()
        if (response.code() != 202 || body == null || body.token.isNotEmpty() ||
            !body.confirmationRequired || body.refresh_token != null || body.user != null) failure(response.code())
        else RtiqaResult.Success(Unit)
    }

    suspend fun resend(email: String) = safe {
        val response = identity.resend(mapOf("email" to email.trim()))
        if (response.isSuccessful) RtiqaResult.Success(Unit) else failure(response.code())
    }

    suspend fun confirm(email: String, code: String) = safe {
        val response = identity.confirm(mapOf("email" to email.trim(), "code" to code))
        if (response.code() == 204) RtiqaResult.Success(Unit) else failure(response.code())
    }

    override suspend fun resetPassword(email: String) = safe {
        val response = identity.resetPassword(mapOf("email" to email.trim()))
        if (response.isSuccessful) RtiqaResult.Success(Unit) else failure(response.code())
    }

    suspend fun completeRecovery(email: String, code: String, password: String) = safe {
        val response = identity.completeRecovery(
            mapOf("email" to email.trim(), "code" to code, "password" to password)
        )
        if (response.code() == 204) RtiqaResult.Success(Unit) else failure(response.code())
    }

    private suspend fun persist(grant: AuthResponseDto, previousSid: String?, expectedRevision: Long? = null): RtiqaResult<UserProfile> {
        val user = grant.user ?: return failure(502)
        val sid = grantSessionId(grant.token, user.id) ?: return failure(502)
        val refresh = grant.refresh_token
        if (user.id.isBlank() || user.email.isBlank() || grant.confirmationRequired ||
            refresh.isNullOrBlank()) return failure(502)
        val entity = UserProfileEntity(id = user.id, name = user.name, email = user.email,
            levelXp = user.totalXp, streakDays = user.streakCount)
        return syncMutex.withLock {
            if (expectedRevision != null && changes.value != expectedRevision) return@withLock failure(401)
            if (previousSid != null && (previousSid != sessionStore.getSessionId() || sid != previousSid ||
                    user.id != securityManager.getEncryptedString(KEY_USER_ID))) {
                if (previousSid == sessionStore.getSessionId()) clearLocalSession()
                return@withLock failure(401)
            }
            withContext(Dispatchers.IO + NonCancellable) {
                try {
                    if (previousSid == null || sessionStore.getActiveOrganizationId() != grant.organization_id) {
                        clearLocalSession()
                    }
                    val previous = if (previousSid != null) userProfileDao.getUserProfile().first() else null
                    val profile = previous?.takeIf { it.id == user.id }?.copy(
                        name = user.name, email = user.email, levelXp = user.totalXp, streakDays = user.streakCount
                    ) ?: entity
                    userProfileDao.insertOrUpdateProfile(profile)
                    preferencesDataStore.setActiveUserId(user.id)
                    sessionStore.install(grant.token, refresh, user.id, grant.organization_id, sid)
                    changes.value++
                    RtiqaResult.Success(profile.toDomain())
                } catch (error: Exception) {
                    clearLocalSession()
                    throw error
                }
            }
        }
    }

    private suspend fun clearLocalSession() = withContext(Dispatchers.IO + NonCancellable) {
        try {
            sessionStore.clearSession()
        } finally {
            changes.value++
            try {
                preferencesDataStore.setActiveUserId(null)
            } finally {
                userProfileDao.clearUserProfile()
                database.clearSensitiveData()
            }
        }
    }

    suspend fun expireSession(id: String): Boolean = syncMutex.withLock {
        if (sessionStore.getSessionId() != id) return@withLock false
        clearLocalSession()
        true
    }

    // Only one refresh can consume a rotating provider grant at a time.
    private suspend fun renew(sid: String): Boolean {
        if (sid != sessionStore.getSessionId() || !sessionStore.matchesOwner()) return false
        val refresh = sessionStore.refreshToken() ?: return false
        val response = identity.refresh(mapOf("refresh_token" to refresh))
        if (response.code() in setOf(400, 401, 403)) {
            expireSession(sid)
            return false
        }
        if (!response.isSuccessful) return false
        val grant = response.body()
        if (grant != null && persist(grant, sid) is RtiqaResult.Success) return true
        expireSession(sid)
        return false
    }

    /** A rejected session is removed. A transport outage is recoverable without replaying a user action. */
    suspend fun maintainSession(validate: Boolean = false): Boolean = operations.withLock {
        val sid = sessionStore.getSessionId() ?: return@withLock false
        try {
            if (RestAuthInterceptor.expiredSession.value == sid) {
                expireSession(sid)
                return@withLock false
            }
            if (sessionStore.refreshToken() == null || !sessionStore.matchesOwner()) {
                expireSession(sid)
                return@withLock false
            }
            if (sessionStore.renewSoon()) {
                if (renew(sid)) return@withLock true
            }
            if (sessionStore.getSessionToken() == null) {
                if (sessionStore.refreshToken() == null) expireSession(sid)
                else changes.value++
                return@withLock false
            }
            if (sessionStore.currentUserId() == null) {
                expireSession(sid)
                return@withLock false
            }
            if (validate) {
                val result = identity.me()
                if (result.code() == 401 || result.code() == 403 ||
                    (result.isSuccessful && result.body()?.get("user_id") != getCurrentUserId())) {
                    expireSession(sid)
                    return@withLock false
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            changes.value++
            sessionStore.currentUserId() != null
        }
    }

    suspend fun rename(sid: String, name: String) = safe {
        operations.withLock {
            if (sessionStore.getSessionId() != sid || sessionStore.getSessionToken() == null) return@withLock failure(401)
            val result = identity.updateName(mapOf("name" to name.trim()))
            if (!result.isSuccessful) return@withLock failure(result.code())
            // The fresh signed JWT carries the updated display_name. Never trust a local draft.
            if (!renew(sid)) return@withLock failure(503)
            RtiqaResult.Success(Unit)
        }
    }

    override suspend fun logout(): RtiqaResult<Unit> = endSession(false)

    suspend fun endSession(everywhere: Boolean): RtiqaResult<Unit> = safe {
        operations.withLock {
            try {
                val sid = sessionStore.getSessionId()
                if (sid != null && sessionStore.getSessionToken() == null && !renew(sid)) {
                    return@withLock failure(503)
                }
                if (sid == null) return@withLock if (everywhere) failure(401) else RtiqaResult.Success(Unit)
                val result = if (everywhere) identity.logoutEverywhere() else identity.logout()
                if (result.isSuccessful) RtiqaResult.Success(Unit) else failure(result.code())
            } finally {
                withContext(NonCancellable) {
                    syncMutex.withLock { clearLocalSession() }
                    // Provider picker state is independent of the encrypted app session.
                    // A provider failure must never prevent local sign-out.
                    try { clearGoogleCredentialState() } catch (_: Exception) { }
                }
            }
        }
    }

    override suspend fun getCurrentUserId(): String? = sessionStore.currentUserId()

    companion object {
        private const val KEY_USER_ID = "user_id"
    }
}
