package com.rtiqa.core.data.repository

import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.data.mapper.toDomain
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.UserProfileEntity
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.repository.AuthRemoteDataSource
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.api.LoginRequestDto
import com.rtiqa.core.network.api.NetworkUserDto
import com.rtiqa.core.network.api.RegisterRequestDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

import com.rtiqa.core.network.session.RestSessionStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AuthRepositoryImpl(
    private val database: com.rtiqa.core.database.RtiqaDatabase,
    private val apiService: RtiqaApiService,
    private val userProfileDao: UserProfileDao,
    private val preferencesDataStore: RtiqaPreferencesDataStore,
    private val securityManager: SecurityManager,
    private val authRemoteDataSource: AuthRemoteDataSource,
    private val sessionStore: RestSessionStore,
    private val syncMutex: Mutex
) : AuthRepositoryContract {


    override fun observeUserSession(): Flow<UserProfile?> {
        return userProfileDao.getUserProfile().map { profile ->
            profile?.takeIf { it.id == getCurrentUserId() }?.toDomain()
        }
    }

    private suspend fun persistAuthenticatedUser(
        token: String,
        netUser: NetworkUserDto,
        organizationId: String?
    ): RtiqaResult.Success<UserProfile> = syncMutex.withLock {
        val previous = securityManager.getEncryptedString(KEY_USER_ID)
        if (previous != netUser.id || sessionStore.getActiveOrganizationId() != organizationId) {
            clearLocalSession()
        }
        sessionStore.saveSession(token, organizationId)
        securityManager.putEncryptedString(KEY_USER_ID, netUser.id)
        preferencesDataStore.setActiveUserId(netUser.id)

        val entity = UserProfileEntity(
            id = netUser.id,
            name = netUser.name,
            email = netUser.email,
            levelXp = netUser.totalXp,
            streakDays = netUser.streakCount
        )
        userProfileDao.insertOrUpdateProfile(entity)
        sessionStore.generateAndSaveSessionId()
        RtiqaResult.Success(entity.toDomain())
    }

    override suspend fun login(email: String, pass: String) = authenticate {
        apiService.login(LoginRequestDto(email = email.trim(), passwordHash = pass))
    }

    override suspend fun register(name: String, email: String, pass: String) = authenticate {
        apiService.register(RegisterRequestDto(name = name, email = email.trim(), passwordHash = pass))
    }

    private suspend fun authenticate(
        request: suspend () -> retrofit2.Response<com.rtiqa.core.network.api.AuthResponseDto>
    ): RtiqaResult<UserProfile> {
        val response = try {
            request()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return RtiqaResult.Error(RtiqaError.NetworkError("Authentication unavailable", cause = e))
        }
        val body = response.body()
        if (!response.isSuccessful || body == null || body.user.id.isBlank()) {
            return RtiqaResult.Error(RtiqaError.AuthError("Authentication failed (HTTP ${response.code()})"))
        }
        if (body.token.isBlank()) {
            return RtiqaResult.Error(RtiqaError.AuthError("تحقق من بريدك الإلكتروني ثم سجّل الدخول"))
        }
        return persistAuthenticatedUser(body.token, body.user, body.organization_id)
    }

    override suspend fun resetPassword(email: String) = authRemoteDataSource.resetPassword(email)

    private suspend fun clearLocalSession() = withContext(Dispatchers.IO + NonCancellable) {
        sessionStore.clearSession()
        securityManager.removeKey(KEY_AUTH_TOKEN)
        securityManager.removeKey(KEY_USER_ID)
        preferencesDataStore.setActiveUserId(null)
        userProfileDao.clearUserProfile()
        database.clearSensitiveData()
    }

    suspend fun expireSession(id: String): Boolean = syncMutex.withLock {
        if (sessionStore.getSessionId() != id) return@withLock false
        clearLocalSession()
        true
    }

    override suspend fun logout(): RtiqaResult<Unit> {
        return try {
            syncMutex.withLock {
                try {
                    authRemoteDataSource.logout()
                } finally {
                    clearLocalSession()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.UnknownError("Failed to logout cleanly.", e))
        }
    }

    override suspend fun getCurrentUserId(): String? {
        val token = sessionStore.getSessionToken() ?: return null
        if (token.startsWith("offline_token_") || token.startsWith("remote_token_")) return null
        return securityManager.getEncryptedString(KEY_USER_ID)
    }

    companion object {
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_USER_ID = "user_id"
    }
}
