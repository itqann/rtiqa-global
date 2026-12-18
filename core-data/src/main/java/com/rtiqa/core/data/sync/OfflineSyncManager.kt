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
    private val userProfileDao: UserProfileDao? = null,
    private val remoteMathOnly: Boolean = false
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
        enqueueOwnedAction(actionType, payloadJson, null)

    // Only math uses this stricter path. The owner is checked under the queue mutex.
    suspend fun enqueueMathRoundForOwner(ownerUserId: String, payloadJson: String): RtiqaResult<Unit> {
        if (ownerUserId.isBlank()) return RtiqaResult.Error(RtiqaError.AuthError("Missing math round owner"))
        return enqueueOwnedAction("GAME_SESSION_RECORD", payloadJson, ownerUserId)
    }

    private suspend fun enqueueOwnedAction(actionType: String, payloadJson: String, expectedMathOwner: String?): RtiqaResult<Unit> {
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
            if (expectedMathOwner != null && expectedMathOwner != userId) {
                return@withLock RtiqaResult.Error(RtiqaError.AuthError("Math round owner changed"))
            }
            try {
                var queueId = UUID.randomUUID().toString()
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
                        if (expectedMathOwner != null) {
                            require(game.gameType == "MATH_SPEED")
                            val pending = syncDao.getPendingSyncItemsList(userId, sessionId)
                            val matching = pending.asSequence().filter { it.actionType == "GAME_SESSION_RECORD" }
                                .mapNotNull { runCatching { QueuedGameSession.adapter.fromJson(it.payloadJson) }.getOrNull() }
                                .filter { it.gameType == "MATH_SPEED" && it.sessionId == game.sessionId }.toList()
                            if (sessionStore.getSessionId() != sessionId || securityManager?.getEncryptedString("user_id") != userId) {
                                return@withLock RtiqaResult.Error(RtiqaError.AuthError("Math round session changed"))
                            }
                            if (matching.isNotEmpty()) {
                                // A legacy recovery may lack answers; never overwrite an already queued original.
                                if (matching.all { it == game } || (game.recordType == "TRAINING" && game.items.isEmpty())) {
                                    scheduleUpload()
                                    return@withLock RtiqaResult.Success(Unit)
                                }
                                return@withLock RtiqaResult.Error(RtiqaError.DatabaseError("Conflicting math round payload"))
                            }
                            queueId = UUID.nameUUIDFromBytes("math:$userId:$sessionId:${game.sessionId}".toByteArray(Charsets.UTF_8)).toString()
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
                    id = queueId,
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

    // A foreground refresh and WorkManager can wake together. Serialize drains
    // without holding the account mutex during network I/O.
    private val uploadMutex = Mutex()

    fun gameSyncSession(owner: String): com.rtiqa.core.network.api.GameSyncSession? =
        synchronized(sessionStore) {
            if (securityManager?.getEncryptedString("user_id") != owner ||
                sessionStore.getSessionToken().isNullOrBlank()) return@synchronized null
            sessionStore.getSessionId()?.takeIf { it.isNotBlank() }?.let {
                com.rtiqa.core.network.api.GameSyncSession(it)
            }
        }

    suspend fun syncPendingItemsNow(): RtiqaResult<Unit> = uploadMutex.withLock { drainPendingItems() }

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
                // Keep other games' pending records intact until their own release is approved.
                .filter { (_, game) -> !remoteMathOnly || game.gameType == "MATH_SPEED" }

            // A math round can be present twice after recovery of a legacy queue. Identical
            // payloads may be acknowledged together; conflicting ones must never be discarded.
            val mathBySession = mutableMapOf<String, QueuedGameSession>()
            val uniquePairs = gamePairs.filter { (_, game) ->
                if (game.gameType != "MATH_SPEED") true else {
                    val previous = mathBySession.putIfAbsent(game.sessionId, game)
                    if (previous != null && previous != game) {
                        return RtiqaResult.Error(RtiqaError.DatabaseError("Conflicting queued math session"))
                    }
                    previous == null
                }
            }
            fun buildGameRequest(batch: List<Pair<SyncQueueEntity, QueuedGameSession>>): NetworkGameSyncBatchRequestDto {
                return NetworkGameSyncBatchRequestDto(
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
            }
            val gameAdapter = RetrofitNetworkClient.createMoshi().adapter(NetworkGameSyncBatchRequestDto::class.java)
            fun exceedsMathRequestLimit(batch: List<Pair<SyncQueueEntity, QueuedGameSession>>): Boolean =
                batch.any { it.second.gameType == "MATH_SPEED" } &&
                    gameAdapter.toJson(buildGameRequest(batch)).toByteArray(Charsets.UTF_8).size > 32_768

            // Preserve chronological order and the existing 25-round cap. Split math
            // requests before exceeding Ktor's 32 KiB body limit.
            val gameBatches = mutableListOf<List<Pair<SyncQueueEntity, QueuedGameSession>>>()
            var nextBatch = mutableListOf<Pair<SyncQueueEntity, QueuedGameSession>>()
            for (pair in uniquePairs) {
                val candidate = nextBatch + pair
                if (nextBatch.isNotEmpty() && (candidate.size > 25 || exceedsMathRequestLimit(candidate))) {
                    gameBatches.add(nextBatch.toList())
                    nextBatch = mutableListOf()
                }
                nextBatch.add(pair)
            }
            if (nextBatch.isNotEmpty()) gameBatches.add(nextBatch.toList())

            for (batch in gameBatches) {
                if (sessionStore.getSessionId() != session ||
                    securityManager?.getEncryptedString("user_id") != owner ||
                    sessionStore.getSessionToken().isNullOrBlank()
                ) {
                    return RtiqaResult.Error(RtiqaError.AuthError())
                }
                if (exceedsMathRequestLimit(batch)) {
                    return RtiqaResult.Error(RtiqaError.DatabaseError("Math round exceeds sync request limit"))
                }
                val request = buildGameRequest(batch)
                val response = apiService.syncGameRecords(request, com.rtiqa.core.network.api.GameSyncSession(session))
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
                val expectedMathIds = request.rounds.filter { it.gameType == "MATH_SPEED" }.map { it.sessionId }.toSet()
                if (expectedMathIds.isNotEmpty()) {
                    val requestedIds = request.rounds.map { it.sessionId }.toSet()
                    if (body.results.any { it.sessionId !in requestedIds } ||
                        expectedMathIds.any { id -> body.results.count { it.sessionId == id && it.gameType == "MATH_SPEED" } != 1 ||
                            body.results.count { it.sessionId == id } != 1 }) {
                        return RtiqaResult.Error(RtiqaError.SyncError("Incomplete or inconsistent math acknowledgement"))
                    }
                }
                val reconciliation = syncMutex.withLock {
                    if (sessionStore.getSessionId() != session ||
                        securityManager?.getEncryptedString("user_id") != owner ||
                        sessionStore.getSessionToken().isNullOrBlank()
                    ) {
                        return@withLock RtiqaResult.Error(RtiqaError.AuthError())
                    }
                    // 1. MUST perform local reconciliation FIRST before deleting any sync queue items.
                    // If local reconciliation fails or throws, the items remain in syncDao to be retried safely.
                    val reconciler = gameSyncReconciler
                    if (expectedMathIds.isNotEmpty() && reconciler == null) {
                        return@withLock RtiqaResult.Error(RtiqaError.SyncError("Missing math result storage"))
                    }
                    reconciler?.onGameBatchSynced(owner, body)

                    val existingProfile = userProfileDao?.getUserProfile()?.firstOrNull()
                    if (existingProfile != null && existingProfile.id == owner) {
                        userProfileDao.insertOrUpdateProfile(
                            existingProfile.copy(levelXp = body.totalXp)
                        )
                    }

                    // 2. Only after local reconciliation succeeds, remove the acknowledged items from the sync queue
                    batch.forEach { (entity, game) ->
                        if (game.sessionId in ackedSessionIds) {
                            syncDao.deleteSyncItem(entity.id)
                        }
                    }
                    // Retire exact legacy duplicates only after the same math session was acknowledged.
                    gamePairs.filter { (queuedEntity, game) -> game.gameType == "MATH_SPEED" &&
                        game.sessionId in expectedMathIds && game.sessionId in ackedSessionIds &&
                        batch.none { (batchEntity, _) -> batchEntity.id == queuedEntity.id }
                    }.forEach { (entity, _) -> syncDao.deleteSyncItem(entity.id) }
                    preferences?.updateLastSyncTimestamp(System.currentTimeMillis())
                    RtiqaResult.Success(Unit)
                }
                if (reconciliation is RtiqaResult.Error) return reconciliation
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
