package com.rtiqa.core.data.repository

import com.rtiqa.core.domain.repository.RemoteSyncDataSource
import com.rtiqa.core.data.mapper.toDomain
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.repository.UserRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Only the identity flow may establish a profile or change its owner and privileges. */
class UserRepositoryImpl(
    private val userProfileDao: UserProfileDao,
    private val currentUserId: suspend () -> String?,
    private val syncMutex: Mutex,
    private val remoteSyncDataSource: RemoteSyncDataSource? = null
) : UserRepositoryContract {

    override fun getUserProfile(): Flow<UserProfile?> =
        userProfileDao.getUserProfile().map { entity ->
            entity?.takeIf { it.id.isNotBlank() && it.id == currentUserId() }?.toDomain()
        }

    override suspend fun updateUserProfile(profile: UserProfile): RtiqaResult<Unit> {
        return try {
            syncMutex.withLock {
                val stored = userProfileDao.getUserProfile().firstOrNull()
                if (stored == null || profile.id.isBlank() || profile.id != currentUserId() ||
                    stored.id != profile.id || stored.isAdmin != profile.isAdmin ||
                    stored.email != profile.email || stored.name != profile.name) {
                    return@withLock RtiqaResult.Error(RtiqaError.AuthError())
                }
                userProfileDao.insertOrUpdateProfile(stored.copy(
                    avatarUrl = profile.avatarUrl, levelXp = profile.levelXp,
                    streakDays = profile.streakDays, isOfflineModeEnabled = profile.isOfflineModeEnabled
                ))
                remoteSyncDataSource?.syncUserProfileToCloud(profile)
                RtiqaResult.Success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.DatabaseError("Failed to update user profile", e))
        }
    }

    override suspend fun addXp(amount: Int): RtiqaResult<Unit> {
        val current = getUserProfile().firstOrNull() ?: return RtiqaResult.Error(RtiqaError.DatabaseError("No authenticated user profile found"))
        val updated = current.addXp(amount)
        return updateUserProfile(updated)
    }

    override suspend fun incrementStreak(): RtiqaResult<Unit> {
        val current = getUserProfile().firstOrNull() ?: return RtiqaResult.Error(RtiqaError.DatabaseError("No authenticated user profile found"))
        val updated = current.incrementStreak()
        return updateUserProfile(updated)
    }
}
