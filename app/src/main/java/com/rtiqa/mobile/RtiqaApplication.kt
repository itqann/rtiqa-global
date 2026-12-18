package com.rtiqa.mobile

import android.app.Application
import androidx.room.withTransaction
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.data.sync.GameSyncReconciler
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.repository.UserRepository
import com.rtiqa.mobile.ui.games.GameProgressRepository

/** WorkManager can receive a reply in a new process before any screen exists. */
class RtiqaApplication : Application(), GameSyncReconciler {
    private val services by lazy { AppDiContainer.getInstance(this) }
    private val database by lazy { RtiqaDatabase.getDatabase(this) }
    private val progress by lazy { GameProgressRepository(database.gameRecordDao()) }
    private val profiles by lazy {
        UserRepository(
            userProfileDao = database.userProfileDao(),
            authDataSource = services.authRemoteDataSource,
            syncDataSource = services.remoteSyncDataSource
        )
    }

    override suspend fun onGameBatchSynced(ownerUserId: String, response: NetworkGameSyncBatchResponseDto) {
        // OfflineSyncManager holds the session mutex until the local transaction commits.
        check(services.authRepository.getCurrentUserId() == ownerUserId)
        database.withTransaction {
            progress.reconcileServerSyncBatch(ownerUserId, response)
            profiles.applyAuthoritativeRewards(ownerUserId, response.totalXp, response.totalCoins)
            check(services.authRepository.getCurrentUserId() == ownerUserId)
        }
    }
}
