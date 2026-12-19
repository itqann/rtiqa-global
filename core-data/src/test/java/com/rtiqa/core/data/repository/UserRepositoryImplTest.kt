package com.rtiqa.core.data.repository

import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.UserProfileEntity
import com.rtiqa.core.domain.model.UserProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UserRepositoryImplTest {

    private class FakeUserProfileDao : UserProfileDao {
        var profileEntity: UserProfileEntity? = UserProfileEntity("u1", "Alex", "alex@rtiqa.com", null, 100, 3)

        override fun getUserProfile() = flowOf(profileEntity)
        override suspend fun insertOrUpdateProfile(profile: UserProfileEntity) {
            profileEntity = profile
        }
        override suspend fun clearUserProfile() {
            profileEntity = null
        }
    }

    @Test
    fun getUserProfile_returnsDomainModel() = runTest {
        val repository = UserRepositoryImpl(FakeUserProfileDao(), { "u1" }, Mutex())
        val user = repository.getUserProfile().first()

        assertNotNull(user)
        assertEquals("Alex", user?.name)
        assertEquals(100, user?.levelXp)
    }

    @Test fun unauthenticatedAndCrossAccountAccessIsRejected() = runTest {
        val dao = FakeUserProfileDao()
        var owner: String? = null
        val repository = UserRepositoryImpl(dao, { owner }, Mutex())
        assertEquals(null, repository.getUserProfile().first())
        owner = "u2"
        assertEquals(null, repository.getUserProfile().first())
        assertEquals(true, repository.addXp(10).isError())
        owner = "u1"
        val account = requireNotNull(repository.getUserProfile().first())
        assertEquals(true, repository.updateUserProfile(account.copy(isAdmin = true)).isError())
        assertEquals(true, repository.updateUserProfile(account.copy(email = "other@example.invalid")).isError())
        assertEquals(true, repository.updateUserProfile(account.copy(id = "u2")).isError())
        assertEquals(account, repository.getUserProfile().first())
    }

    @Test
    fun addXp_incrementsUserXp() = runTest {
        val dao = FakeUserProfileDao()
        val repository = UserRepositoryImpl(dao, { "u1" }, Mutex())

        repository.addXp(50)

        val updated = repository.getUserProfile().first()
        assertEquals(150, updated?.levelXp)
    }

    @Test
    fun incrementStreak_incrementsStreakDays() = runTest {
        val dao = FakeUserProfileDao()
        val repository = UserRepositoryImpl(dao, { "u1" }, Mutex())

        repository.incrementStreak()

        val updated = repository.getUserProfile().first()
        assertEquals(4, updated?.streakDays)
    }
}
