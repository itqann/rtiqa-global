package com.rtiqa.core.data.sync

import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.data.mapper.toEntity
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.repository.OfflineSyncContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.NetworkGameSessionSyncItemDto
import com.rtiqa.core.network.api.NetworkGameSyncBatchRequestDto
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.session.RestSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal data class QueuedLesson(
    val lessonId: String, val courseId: String, val progress: Double, val orgId: String? = null
) {
    companion object {
        val adapter = RetrofitNetworkClient.createMoshi().adapter(QueuedLesson::class.java)
    }
}

internal data class QueuedGameSession(
    val sessionId: String,
    val gameType: String,
    val difficulty: String,
    val ageGroup: String = "JUNIORS",
    val correctCount: Int,
    val totalCount: Int,
    val mistakesCount: Int = 0,
    val durationSeconds: Int = 0,
    val comboPeak: Int = 0,
    val playedAt: Long? = null,
    val recordType: String = "VERIFIED_ACHIEVEMENT",
    val items: List<com.rtiqa.core.network.api.NetworkGameItemTelemetryDto> = emptyList()
) {
    companion object {
        val adapter = RetrofitNetworkClient.createMoshi().adapter(QueuedGameSession::class.java)
    }
}

fun interface GameSyncReconciler {
    suspend fun onGameBatchSynced(ownerUserId: String, response: NetworkGameSyncBatchResponseDto)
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
    private val scheduleUpload: () -> Unit = {},
    private val userProfileDao: UserProfileDao? = null
) : OfflineSyncContract {
    private val tag = "OfflineSyncManager"

    @Volatile
    private var gameSyncReconciler: GameSyncReconciler? = null

    fun setGameSyncReconciler(reconciler: GameSyncReconciler?) {
        gameSyncReconciler = reconciler
    }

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

    override suspend fun enqueueOfflineAction(actionType: String, payloadJson: String): RtiqaResult<Unit> =
        enqueueForOwner(actionType, payloadJson, null)

    suspend fun enqueueGameSessionForOwner(ownerUserId: String, payloadJson: String): RtiqaResult<Unit> =
        enqueueForOwner("GAME_SESSION_RECORD", payloadJson, ownerUserId)

    // Inspect the active queue once on reconnect, even with a long offline backlog.
    suspend fun queuedGameSessionIdsForOwner(owner: String): Set<String> = syncMutex.withLock {
        val session = sessionStore.getSessionId()
        if (session.isNullOrBlank() || securityManager?.getEncryptedString("user_id") != owner) {
            return@withLock emptySet()
        }
        syncDao.getPendingSyncItemsList(owner, session).asSequence()
            .filter { it.actionType == "GAME_SESSION_RECORD" }
            .mapNotNull { runCatching { QueuedGameSession.adapter.fromJson(it.payloadJson)?.sessionId }.getOrNull() }
            .toSet()
    }

    private suspend fun enqueueForOwner(actionType: String, payloadJson: String, expectedOwner: String?): RtiqaResult<Unit> {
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
            if (expectedOwner != null && expectedOwner != userId) {
                return@withLock RtiqaResult.Error(RtiqaError.AuthError("Game owner changed"))
            }
            try {
                var finalPayload = payloadJson
                val orgId = sessionStore.getActiveOrganizationId()
                when (actionType) {
                    "LESSON_PROGRESS_UPDATE" -> {
                        if (orgId.isNullOrBlank()) return@withLock RtiqaResult.Error(RtiqaError.AuthError())
                        val lesson = requireNotNull(QueuedLesson.adapter.fromJson(payloadJson))
                        require(lesson.progress in 0.0..1.0)
                        finalPayload = QueuedLesson.adapter.toJson(lesson.copy(orgId = orgId))
                    }
                    "GAME_SESSION_RECORD" -> {
                        val game = requireNotNull(QueuedGameSession.adapter.fromJson(payloadJson))
                        require(game.sessionId.isNotBlank() && game.gameType.isNotBlank() && game.difficulty.isNotBlank())
                        require(game.totalCount >= 1 && game.correctCount in 0..game.totalCount)
                        require(game.mistakesCount >= 0 && game.durationSeconds >= 0 && game.comboPeak in 0..game.correctCount)
                        // Strip any untrusted fields and store only server-verifiable gameplay metrics.
                        finalPayload = QueuedGameSession.adapter.toJson(game)
                        // A crash can leave a saved record and its already-enqueued action.
                        if (expectedOwner != null) {
                            val existing = syncDao.getPendingSyncItemsList(userId, sessionId)
                                .filter { it.actionType == "GAME_SESSION_RECORD" }
                                .firstOrNull { runCatching { QueuedGameSession.adapter.fromJson(it.payloadJson)?.sessionId }.getOrNull() == game.sessionId }
                            if (existing != null) {
                                return@withLock if (QueuedGameSession.adapter.fromJson(existing.payloadJson) == game)
                                    RtiqaResult.Success(Unit)
                                else RtiqaResult.Error(RtiqaError.DatabaseError("Conflicting queued game session"))
                            }
                        }
                    }
                    else -> {
                        if (!orgId.isNullOrBlank()) {
                            try {
                                val json = org.json.JSONObject(payloadJson)
                                json.put("orgId", orgId)
                                finalPayload = json.toString()
                            } catch (e: Exception) {
                                RtiqaLog.w(tag, "Could not embed orgId into payloadJson", e)
                            }
                        }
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
                if (actionType == "LESSON_PROGRESS_UPDATE" || actionType == "GAME_SESSION_RECORD") {
                    scheduleUpload()
                }
                RtiqaLog.i(tag, "Queued offline action ($actionType) into SyncQueue database.")
                RtiqaResult.Success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RtiqaResult.Error(RtiqaError.DatabaseError("Failed to enqueue offline action", e))
            }
        }
    }

    // Serialize worker and foreground drains before they read the same pending items.
    private val drainMutex = Mutex()

    suspend fun syncPendingItemsNow(): RtiqaResult<Unit> = drainMutex.withLock { drainPendingItems() }

    private suspend fun drainPendingItems(): RtiqaResult<Unit> {
        val session = sessionStore.getSessionId() ?: return RtiqaResult.Success(Unit)
        val owner = securityManager?.getEncryptedString("user_id") ?: return RtiqaResult.Success(Unit)
        val org = sessionStore.getActiveOrganizationId()
        return try {
            val pendingItems = syncDao.getPendingSyncItemsList(owner, session)

            if (!org.isNullOrBlank()) {
                val lessonBatches = pendingItems
                    .filter {
                        it.actionType == "LESSON_PROGRESS_UPDATE" &&
                            runCatching { QueuedLesson.adapter.fromJson(it.payloadJson)?.orgId }.getOrNull() == org
                    }
                    .chunked(25)

                for (batch in lessonBatches) {
                    if (sessionStore.getSessionId() != session || sessionStore.getActiveOrganizationId() != org ||
                        sessionStore.getSessionToken() == null
                    ) {
                        return RtiqaResult.Error(RtiqaError.AuthError())
                    }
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
                        if (sessionStore.getSessionId() != session || sessionStore.getActiveOrganizationId() != org) {
                            return RtiqaResult.Error(RtiqaError.AuthError())
                        }
                        batch.forEach { syncDao.deleteSyncItem(it.id) }
                        preferences?.updateLastSyncTimestamp(System.currentTimeMillis())
                    }
                }
            }

            val gamePairs = pendingItems
                .filter { it.actionType == "GAME_SESSION_RECORD" }
                .sortedBy { it.createdAt }
                .mapNotNull { entity ->
                    val parsed = runCatching { QueuedGameSession.adapter.fromJson(entity.payloadJson) }.getOrNull()
                    if (parsed != null && parsed.sessionId.isNotBlank()) entity to parsed else null
                }

            // A full offline memory round can contain 100 attempts. Limit the encoded
            // payload as well as the round count, otherwise a backlog can exceed the 32 KiB API limit.
            for (batch in boundedGameBatches(gamePairs) { (_, game) ->
                QueuedGameSession.adapter.toJson(game).toByteArray(Charsets.UTF_8).size
            }) {
                if (sessionStore.getSessionId() != session ||
                    securityManager?.getEncryptedString("user_id") != owner ||
                    sessionStore.getSessionToken().isNullOrBlank()
                ) {
                    return RtiqaResult.Error(RtiqaError.AuthError())
                }
                val request = NetworkGameSyncBatchRequestDto(
                    rounds = batch.map { (_, game) ->
                        NetworkGameSessionSyncItemDto(
                            sessionId = game.sessionId,
                            gameType = game.gameType,
                            difficulty = game.difficulty,
                            ageGroup = game.ageGroup,
                            correctCount = game.correctCount,
                            totalCount = game.totalCount,
                            mistakesCount = game.mistakesCount,
                            durationSeconds = game.durationSeconds,
                            comboPeak = game.comboPeak,
                            playedAt = game.playedAt,
                            recordType = game.recordType,
                            items = game.items
                        )
                    }
                )
                // Hold the same account-transition mutex used by login/logout while the
                // interceptor selects the bearer and sends this bounded batch.
                syncMutex.withLock {
                    if (sessionStore.getSessionId() != session ||
                        securityManager?.getEncryptedString("user_id") != owner ||
                        sessionStore.getSessionToken().isNullOrBlank()
                    ) return RtiqaResult.Error(RtiqaError.AuthError())
                    val response = apiService.syncGameRecords(request)
                    if (!response.isSuccessful) {
                        val code = response.code()
                        return if (code == 401 || code == 403) {
                            RtiqaResult.Error(RtiqaError.AuthError("Game sync rejected (HTTP $code)"))
                        } else {
                            RtiqaResult.Error(RtiqaError.NetworkError("Game sync HTTP $code", statusCode = code))
                        }
                    }
                    val body = response.body()
                    if (body == null || !body.success) {
                        return RtiqaResult.Error(RtiqaError.NetworkError(statusCode = response.code()))
                    }
                    val ackedSessionIds = body.results.mapTo(mutableSetOf()) { it.sessionId }
                    if (ackedSessionIds != batch.map { it.second.sessionId }.toSet() ||
                        body.results.size != ackedSessionIds.size) {
                        return RtiqaResult.Error(RtiqaError.SyncError("Unexpected game acknowledgement"))
                    }
                    if (sessionStore.getSessionId() != session ||
                        securityManager?.getEncryptedString("user_id") != owner ||
                        sessionStore.getSessionToken().isNullOrBlank()
                    ) {
                        return RtiqaResult.Error(RtiqaError.AuthError())
                    }
                    // A server ACK alone is insufficient. Keep the queue until Room commits the result.
                    val reconciler = gameSyncReconciler
                        ?: return RtiqaResult.Error(RtiqaError.SyncError("Missing game reconciliation handler"))
                    reconciler.onGameBatchSynced(owner, body)

                    val existingProfile = userProfileDao?.getUserProfile()?.firstOrNull()
                    if (existingProfile != null && existingProfile.id == owner) {
                        userProfileDao.insertOrUpdateProfile(
                            existingProfile.copy(levelXp = body.totalXp)
                        )
                    }

                    batch.forEach { (entity, game) ->
                        if (game.sessionId in ackedSessionIds) {
                            syncDao.deleteSyncItem(entity.id)
                        }
                    }
                    preferences?.updateLastSyncTimestamp(System.currentTimeMillis())
                }
            }

            RtiqaResult.Success(Unit)
        } catch (e: CancellationException) {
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

/** Reserve JSON envelope overhead; keep each request below the server limit of 32768 bytes. */
internal fun <T> boundedGameBatches(items: List<T>, encodedSize: (T) -> Int): List<List<T>> {
    val result = mutableListOf<List<T>>()
    var batch = mutableListOf<T>()
    var size = 32
    for (item in items) {
        val cost = encodedSize(item) + 2
        require(cost + 32 <= 30_000) { "Game record exceeds safe request size" }
        if (batch.isNotEmpty() && (batch.size >= 25 || size + cost > 30_000)) {
            result.add(batch)
            batch = mutableListOf()
            size = 32
        }
        batch.add(item)
        size += cost
    }
    if (batch.isNotEmpty()) result.add(batch)
    return result
}
