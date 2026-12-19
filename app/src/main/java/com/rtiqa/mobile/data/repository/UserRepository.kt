package com.rtiqa.mobile.data.repository

import com.rtiqa.core.domain.repository.AuthRemoteDataSource
import com.rtiqa.core.domain.repository.RemoteSyncDataSource
import com.rtiqa.mobile.data.local.dao.UserProfileDao
import com.rtiqa.mobile.data.local.entity.UserProfileEntity
import com.rtiqa.mobile.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

class UserRepository(
    private val userProfileDao: UserProfileDao,
    private val authDataSource: AuthRemoteDataSource,
    private val syncDataSource: RemoteSyncDataSource
) {

    val userProfile: Flow<UserProfile> = userProfileDao.getUserProfile().map { entity ->
        val uid = authDataSource.getCurrentUserId().orEmpty()
        entity?.takeIf { it.id == uid }?.toDomain() ?: UserProfile(id = uid)
    }

    suspend fun createUser(id: String, name: String, email: String): UserProfile {
        check(id == authDataSource.getCurrentUserId().orEmpty())
        val entity = UserProfileEntity(
            id = id,
            name = name,
            email = email,
            avatarResName = "img_ai_tutor_avatar_1785095337393",
            xp = 0,
            coins = 0,
            level = 1,
            streakDays = 1,
            currentGoal = "",
            language = "ar",
            isOfflineAutoSyncEnabled = true,
            isDarkMode = true
        )
        userProfileDao.saveUserProfile(entity)
        syncWithFirestore(entity.toDomain())
        return entity.toDomain()
    }

    suspend fun fetchUserProfileFromFirestore(userId: String): UserProfile? {
        if (userId.isBlank() || userId != authDataSource.getCurrentUserId()) return null
        val result = syncDataSource.fetchUserProfileFromCloud(userId)
        if (result is com.rtiqa.core.domain.result.RtiqaResult.Success && result.data != null) {
            val coreProfile = result.data!!
            if (coreProfile.id != userId || authDataSource.getCurrentUserId() != userId) return null
            val entity = UserProfileEntity(
                id = coreProfile.id,
                name = coreProfile.name,
                email = coreProfile.email,
                avatarResName = "img_ai_tutor_avatar_1785095337393",
                xp = coreProfile.levelXp,
                coins = 0,
                level = (coreProfile.levelXp / 100).coerceAtLeast(1),
                streakDays = coreProfile.streakDays,
                currentGoal = "",
                language = "ar",
                isOfflineAutoSyncEnabled = true,
                isDarkMode = true
            )
            userProfileDao.saveUserProfile(entity)
            return entity.toDomain(isAdmin = coreProfile.isAdmin)
        }
        return null
    }

    suspend fun syncWithFirestore(profile: UserProfile) {
        if (profile.id.isBlank() || profile.id != authDataSource.getCurrentUserId()) return
        val coreProfile = com.rtiqa.core.domain.model.UserProfile(
            id = profile.id,
            name = profile.name,
            email = profile.email,
            avatarUrl = null,
            levelXp = profile.xp,
            streakDays = profile.streakDays,
            isAdmin = false,
            isOfflineModeEnabled = profile.isOfflineAutoSyncEnabled
        )
        syncDataSource.syncUserProfileToCloud(coreProfile)
    }

    suspend fun updateUserProfile(profile: UserProfile) {
        check(profile.id == authDataSource.getCurrentUserId().orEmpty())
        val entity = UserProfileEntity(
            id = profile.id,
            name = profile.name,
            email = profile.email,
            avatarResName = profile.avatarResName,
            xp = profile.xp,
            coins = profile.coins,
            level = profile.level,
            streakDays = profile.streakDays,
            currentGoal = profile.currentGoal,
            language = profile.language,
            isOfflineAutoSyncEnabled = profile.isOfflineAutoSyncEnabled,
            isDarkMode = profile.isDarkMode
        )
        userProfileDao.saveUserProfile(entity)
        syncWithFirestore(profile)
    }

    suspend fun addRewards(xpGained: Int, coinsGained: Int) {
        if (xpGained <= 0 && coinsGained <= 0) return
        val safeXp = xpGained.coerceAtLeast(0)
        val safeCoins = coinsGained.coerceAtLeast(0)
        val activeId = authDataSource.getCurrentUserId() ?: ""
        val existing = userProfileDao.getUserProfileById(activeId).firstOrNull()
            ?.takeIf { it.id == activeId }
        if (existing == null) {
            userProfileDao.saveUserProfile(
                UserProfileEntity(
                    id = activeId,
                    name = "",
                    email = "",
                    avatarResName = "img_ai_tutor_avatar_1785095337393",
                    xp = safeXp,
                    coins = safeCoins,
                    level = (safeXp / 100).coerceAtLeast(1),
                    streakDays = 1,
                    currentGoal = "",
                    language = "ar",
                    isOfflineAutoSyncEnabled = true,
                    isDarkMode = false
                )
            )
        } else {
            userProfileDao.addRewards(existing.id, safeXp, safeCoins)
        }
    }

    suspend fun updateLanguage(language: String) {
        val activeId = authDataSource.getCurrentUserId() ?: ""
        userProfileDao.updateLanguage(activeId, language)
    }

    suspend fun updateTheme(isDark: Boolean) {
        val activeId = authDataSource.getCurrentUserId() ?: ""
        userProfileDao.updateTheme(activeId, isDark)
    }

    suspend fun updateOfflineAutoSync(enabled: Boolean) {
        val activeId = authDataSource.getCurrentUserId() ?: ""
        userProfileDao.updateOfflineAutoSync(activeId, enabled)
    }

    suspend fun syncAuthoritativeProfile(
        userId: String,
        name: String,
        email: String,
        totalXp: Int,
        totalCoins: Int,
        streakDays: Int
    ) {
        if (userId.isBlank() || userId != authDataSource.getCurrentUserId()) return
        val existing = userProfileDao.getUserProfileById(userId).firstOrNull()?.takeIf { it.id == userId }
        userProfileDao.deleteOtherProfiles(userId)
        val safeXp = totalXp.coerceAtLeast(0)
        val safeCoins = totalCoins.coerceAtLeast(0)
        userProfileDao.saveUserProfile(
            UserProfileEntity(
                id = userId,
                name = name,
                email = email,
                avatarResName = existing?.avatarResName ?: "img_ai_tutor_avatar_1785095337393",
                xp = safeXp,
                coins = safeCoins,
                level = (safeXp / 100).coerceAtLeast(1),
                streakDays = streakDays.coerceAtLeast(0),
                currentGoal = existing?.currentGoal ?: "",
                language = existing?.language ?: "ar",
                isOfflineAutoSyncEnabled = existing?.isOfflineAutoSyncEnabled ?: true,
                isDarkMode = existing?.isDarkMode ?: false
            )
        )
    }

    suspend fun applyAuthoritativeRewards(userId: String, totalXp: Int, totalCoins: Int) {
        if (userId.isBlank() || userId != authDataSource.getCurrentUserId()) return
        val safeXp = totalXp.coerceAtLeast(0)
        val safeCoins = totalCoins.coerceAtLeast(0)
        val updatedRows = userProfileDao.setAuthoritativeRewards(userId, safeXp, safeCoins)
        if (updatedRows == 0) {
            userProfileDao.deleteOtherProfiles(userId)
            userProfileDao.saveUserProfile(
                UserProfileEntity(
                    id = userId,
                    name = "",
                    email = "",
                    avatarResName = "img_ai_tutor_avatar_1785095337393",
                    xp = safeXp,
                    coins = safeCoins,
                    level = (safeXp / 100).coerceAtLeast(1),
                    streakDays = 0,
                    currentGoal = "",
                    language = "ar",
                    isOfflineAutoSyncEnabled = true,
                    isDarkMode = false
                )
            )
        }
    }

    suspend fun clearAuthenticatedProfiles() {
        userProfileDao.deleteOtherProfiles("")
    }

    private fun UserProfileEntity.toDomain(isAdmin: Boolean = false) = UserProfile(
        id = id,
        name = name,
        email = email,
        avatarResName = avatarResName,
        xp = xp,
        coins = coins,
        level = level,
        streakDays = streakDays,
        currentGoal = currentGoal,
        language = language,
        isOfflineAutoSyncEnabled = isOfflineAutoSyncEnabled,
        isDarkMode = isDarkMode,
        isAdmin = isAdmin
    )
}
