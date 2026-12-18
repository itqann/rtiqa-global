package com.rtiqa.mobile

import android.app.Application
import androidx.room.withTransaction
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.data.sync.GameSyncReconciler
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.repository.UserRepository
import com.rtiqa.mobile.ui.games.GameProgressRepository

/** Reconcile foreground and background uploads without retaining a screen or its ViewModel. */
class RtiqaApplication : Application(), GameSyncReconciler {
    override suspend fun onGameBatchSynced(ownerUserId: String, response: NetworkGameSyncBatchResponseDto) {
        val container = AppDiContainer.getInstance(this)
        check(ownerUserId.isNotBlank() && ownerUserId == container.authRepository.getCurrentUserId())
        val db = RtiqaDatabase.getDatabase(this)
        val users = UserRepository(db.userProfileDao(), container.authRemoteDataSource, container.remoteSyncDataSource)
        db.withTransaction {
            GameProgressRepository(db.gameRecordDao()).reconcileServerSyncBatch(ownerUserId, response)
            users.applyAuthoritativeRewards(ownerUserId, response.totalXp, response.totalCoins)
        }
    }
}
