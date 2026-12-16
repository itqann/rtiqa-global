package com.rtiqa.core.data.sync

import com.rtiqa.core.data.mapper.toEntity
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.repository.OfflineSyncContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.network.api.RtiqaApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.network.RetrofitNetworkClient

import com.rtiqa.core.network.session.RestSessionStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class QueuedLesson(
    val lessonId: String, val courseId: String, val progress: Double, val orgId: String? = null
) {
    companion object {
        val adapter = RetrofitNetworkClient.createMoshi().adapter(QueuedLesson::class.java)
    }
}

/**
 * Manager responsible for triggering and queuing offline synchronization.
 */
class OfflineSyncManager(
    private val apiService: RtiqaApiService,
    private val courseDao: CourseDao,
    private val syncDao: SyncDao,
    private val syncMutex: Mutex,
    private val sessionStore: RestSessionStore,
    private val securityManager: com.rtiqa.core.security.SecurityManager? = null,
    private val preferences: RtiqaPreferencesDataStore? = null,
    private val scheduleUpload: () -> Unit = {}
) : OfflineSyncContract {
    private val tag = "OfflineSyncManager"

    override suspend fun syncRemoteCourses(): RtiqaResult<Unit> {
        return try {
            val response = apiService.getCourses()
            if (response.isSuccessful) {
                val dtos = response.body().orEmpty()
                val entities = dtos.map { it.toEntity() }
                courseDao.insertCourses(entities)
                RtiqaLog.i(tag, "Successfully synced ${entities.size} remote courses into database.")
                RtiqaResult.Success(Unit)
            } else {
                RtiqaLog.w(tag, "Remote course fetch returned error code: ${response.code()}")
                RtiqaResult.Error(RtiqaError.NetworkError("HTTP error ${response.code()}: ${response.message()}", statusCode = response.code()))
            }
        } catch (e: Exception) {
            RtiqaLog.e(tag, "Failed to sync remote courses", e)
            RtiqaResult.Error(RtiqaError.SyncError("Failed to sync remote courses", e))
        }
    }

    override suspend fun enqueueOfflineAction(actionType: String, payloadJson: String): RtiqaResult<Unit> {
        return syncMutex.withLock {
            val sessionId = sessionStore.getSessionId()
            if (sessionId.isNullOrBlank()) {
                RtiqaLog.w(tag, "Refusing to enqueue offline action: No active session")
                return@withLock RtiqaResult.Error(RtiqaError.AuthError("No active session"))
            }
            val userId = securityManager?.getEncryptedString("user_id")
            if (userId.isNullOrBlank()) {
                RtiqaLog.w(tag, "Refusing to enqueue offline action: No authenticated user ID")
                return@withLock RtiqaResult.Error(RtiqaError.AuthError("No authenticated user ID"))
            }
            try {
                var finalPayload = payloadJson
                val orgId = sessionStore.getActiveOrganizationId()
                if (actionType == "LESSON_PROGRESS_UPDATE") {
                    if (orgId.isNullOrBlank()) return@withLock RtiqaResult.Error(RtiqaError.AuthError())
                    val lesson = requireNotNull(QueuedLesson.adapter.fromJson(payloadJson))
                    require(lesson.progress in 0.0..1.0)
                    finalPayload = QueuedLesson.adapter.toJson(lesson.copy(orgId = orgId))
                } else if (!orgId.isNullOrBlank()) {
                    try {
                        val json = org.json.JSONObject(payloadJson)
                        json.put("orgId", orgId)
                        finalPayload = json.toString()
                    } catch (e: Exception) {
                        RtiqaLog.w(tag, "Could not embed orgId into payloadJson", e)
                    }
                }
                val syncItem = SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    actionType = actionType,
                    payloadJson = finalPayload,
                    createdAt = System.currentTimeMillis(),
                    ownerUserId = userId,
                    ownerSessionId = sessionId
                )
                syncDao.insertSyncItem(syncItem)
                if (actionType == "LESSON_PROGRESS_UPDATE") scheduleUpload()
                RtiqaLog.i(tag, "Queued offline action ($actionType) into SyncQueue database.")
                RtiqaResult.Success(Unit)
            } catch (e: Exception) {
                RtiqaResult.Error(RtiqaError.DatabaseError("Failed to enqueue offline action", e))
            }
        }
    }

    suspend fun syncPendingItemsNow(): RtiqaResult<Unit> {
        val session = sessionStore.getSessionId() ?: return RtiqaResult.Success(Unit)
        val owner = securityManager?.getEncryptedString("user_id") ?: return RtiqaResult.Success(Unit)
        val org = sessionStore.getActiveOrganizationId() ?: return RtiqaResult.Success(Unit)
        return try {
            val batches = syncDao.getPendingSyncItemsList(owner, session)
                .filter { it.actionType == "LESSON_PROGRESS_UPDATE" &&
                    runCatching { QueuedLesson.adapter.fromJson(it.payloadJson)?.orgId }.getOrNull() == org
                }.chunked(25)
            for (batch in batches) {
                if (sessionStore.getSessionId() != session || sessionStore.getActiveOrganizationId() != org ||
                    sessionStore.getSessionToken() == null) return RtiqaResult.Error(RtiqaError.AuthError())
                val payload = com.rtiqa.core.network.api.NetworkSyncPayloadDto(
                    userId = owner,
                    progressUpdates = batch.map { mapOf("id" to it.id, "type" to it.actionType, "payload" to it.payloadJson) },
                    lastSyncedTimestamp = System.currentTimeMillis()
                )
                val response = apiService.syncOfflineData(payload)
                if (!response.isSuccessful || response.body()?.success != true) {
                    return RtiqaResult.Error(RtiqaError.NetworkError(statusCode = response.code()))
                }
                syncMutex.withLock {
                    if (sessionStore.getSessionId() != session || sessionStore.getActiveOrganizationId() != org) return RtiqaResult.Error(RtiqaError.AuthError())
                    batch.forEach { syncDao.deleteSyncItem(it.id) }
                    preferences?.updateLastSyncTimestamp(System.currentTimeMillis())
                }
            }
            RtiqaResult.Success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.SyncError(cause = e))
        }
    }

    override fun observePendingSyncCount(): Flow<Int> {
        val sessionId = sessionStore.getSessionId()
        val userId = securityManager?.getEncryptedString("user_id")
        if (sessionId.isNullOrBlank() || userId.isNullOrBlank()) {
            return flowOf(0)
        }
        return syncDao.getAllPendingSyncItems(userId, sessionId).map { it.size }
    }
}
