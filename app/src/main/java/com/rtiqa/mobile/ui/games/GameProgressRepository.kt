package com.rtiqa.mobile.ui.games

import com.rtiqa.core.data.sync.OfflineSyncManager
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.mobile.data.local.dao.GameRecordDao
import com.rtiqa.mobile.data.local.entity.GameRecordEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class GameProgressRepository(
    private val gameRecordDao: GameRecordDao,
    private val offlineSyncManager: OfflineSyncManager? = null,
    private val apiService: RtiqaApiService? = null,
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val tag = "GameProgressRepository"

    fun currentUtcDayKey(nowMillis: Long = currentTimeMillisProvider()): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(nowMillis))
    }

    fun observeRecentRecords(ownerUserId: String, limit: Int = 25): Flow<List<GameScoreRecord>> =
        gameRecordDao.observeRecentRecords(ownerUserId, limit).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeRecord(ownerUserId: String, sessionId: String): Flow<GameScoreRecord?> =
        gameRecordDao.observeRecord(ownerUserId, sessionId).map { it?.toDomain() }

    fun observeTodayXp(ownerUserId: String): Flow<Int> =
        gameRecordDao.observeTodayXp(ownerUserId, currentUtcDayKey())

    fun observeTotalCompletedCount(ownerUserId: String): Flow<Int> =
        gameRecordDao.observeTotalCompletedCount(ownerUserId)

    fun observePendingSyncCount(ownerUserId: String): Flow<Int> =
        gameRecordDao.observePendingSyncCount(ownerUserId)

    fun observeStatsByGame(ownerUserId: String): Flow<Map<GameType, GameDomainStats>> =
        gameRecordDao.observeStatsByGame(ownerUserId).map { rows ->
            rows.mapNotNull { row ->
                val type = runCatching { GameType.valueOf(row.gameType) }.getOrNull() ?: return@mapNotNull null
                type to GameDomainStats(bestScore = row.bestScore, gamesPlayed = row.gamesCount)
            }.toMap()
        }

    fun observeStreakDays(ownerUserId: String): Flow<Int> =
        gameRecordDao.observeActiveDaysDesc(ownerUserId).map { days ->
            computeConsecutiveDays(days, currentUtcDayKey())
        }

    suspend fun submitCompletedRound(
        ownerUserId: String,
        isAuthenticated: Boolean,
        submission: GameRoundSubmission
    ): GameSubmissionResult {
        require(submission.expectedOwnerKey == null || submission.expectedOwnerKey == ownerUserId)
        val now = currentTimeMillisProvider()
        val dayKey = currentUtcDayKey(now)
        val todayXp = gameRecordDao.getTodayXp(ownerUserId, dayKey)
        val todaySameGameCount = gameRecordDao.getTodayRewardRoundCount(ownerUserId, submission.gameType.name, dayKey)

        val math = submission.gameType == GameType.MATH_SPEED
        val memory = submission.gameType == GameType.MEMORY_MATRIX
        val durable = math || memory
        val evaluated = GameScoringEngine.evaluate(
            submission = if (math && !isAuthenticated) submission.copy(recordType = "TRAINING") else submission,
            todayXpAlreadyEarned = todayXp,
            todayRoundsForSameGame = todaySameGameCount
        )

        val totalSafe = submission.totalCount.coerceAtLeast(1)
        val correctSafe = submission.correctCount.coerceIn(0, totalSafe)
        val mistakesSafe = submission.mistakesCount.coerceAtLeast(0)
        val durationSafe = submission.durationSeconds.coerceAtLeast(0)
        val comboSafe = submission.comboPeak.coerceIn(0, correctSafe)

        val initialSyncStatus = when {
            !isAuthenticated -> GameSyncStatus.LOCAL_ONLY
            durable -> GameSyncStatus.QUEUED_PENDING_INSERT
            else -> GameSyncStatus.QUEUED_FOR_SYNC
        }
        val initialRecordType = if (durable) evaluated.recordType else submission.recordType
        val initialIsVerified = evaluated.isVerified && !durable
        val itemsArray = JSONArray()
        for (item in submission.items) {
            itemsArray.put(JSONObject().apply {
                put("itemId", item.itemId)
                put("selectedAnswer", item.selectedAnswer)
                put("isCorrect", item.isCorrect)
                put("responseTimeMs", item.responseTimeMs)
            })
        }
        val payloadJson = JSONObject().apply {
            put("sessionId", submission.sessionId)
            put("gameType", submission.gameType.name)
            put("difficulty", submission.difficulty.name)
            put("ageGroup", submission.ageGroup.name)
            put("correctCount", correctSafe)
            put("totalCount", totalSafe)
            put("mistakesCount", mistakesSafe)
            put("durationSeconds", durationSafe)
            put("comboPeak", comboSafe)
            put("playedAt", now)
            put("recordType", initialRecordType)
            put("items", itemsArray)
        }.toString()

        val entity = GameRecordEntity(
            sessionId = submission.sessionId,
            ownerUserId = ownerUserId,
            gameType = submission.gameType.name,
            difficulty = submission.difficulty.name,
            ageGroup = submission.ageGroup.name,
            score = evaluated.score,
            maxScore = evaluated.maxScore,
            correctCount = correctSafe,
            totalCount = totalSafe,
            accuracyPercent = evaluated.accuracyPercent,
            xpEarned = evaluated.xpEarned,
            coinsEarned = evaluated.coinsEarned,
            durationSeconds = durationSafe,
            comboPeak = comboSafe,
            playedAt = now,
            dayKeyUtc = dayKey,
            syncStatus = initialSyncStatus.code,
            isVerified = initialIsVerified,
            recordType = initialRecordType,
            mistakesCount = mistakesSafe,
            mathSyncPayload = if (math && isAuthenticated) payloadJson else null,
            pendingPayloadJson = if (memory && isAuthenticated) payloadJson else null
        )

        // Atomic primary-key deduplication: rowId == -1L means this sessionId was already recorded.
        val rowId = gameRecordDao.insertRecordIfAbsent(entity)
        val isNew = rowId != -1L

        val syncMgr = offlineSyncManager
        if (isNew && isAuthenticated && syncMgr != null) {
            val enqueueResult = try {
                if (durable) syncMgr.enqueueGameSessionForOwner(ownerUserId, payloadJson)
                else syncMgr.enqueueOfflineAction("GAME_SESSION_RECORD", payloadJson)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RtiqaResult.Error(RtiqaError.DatabaseError("Enqueue threw exception", e))
            }
            if (durable && enqueueResult is RtiqaResult.Success) {
                gameRecordDao.updateSyncStatus(ownerUserId, entity.sessionId, GameSyncStatus.QUEUED_FOR_SYNC.code)
            }

            if (enqueueResult is RtiqaResult.Error) {
                // Initial enqueue failed: mark as QUEUED_PENDING_INSERT so syncWithServer knows it is NOT yet in syncDao and will re-enqueue it.
                gameRecordDao.updateSyncStatus(ownerUserId, entity.sessionId, GameSyncStatus.QUEUED_PENDING_INSERT.code)
                RtiqaLog.w(tag, "Initial offline queue insertion failed for ${entity.sessionId}, marked for self-healing: $enqueueResult")
            }
        }

        val persisted = gameRecordDao.getRecord(entity.sessionId, ownerUserId)
            ?: error("Game record could not be read for the active owner")
        check(persisted.gameType == entity.gameType) { "Round ID already belongs to a different game" }
        return GameSubmissionResult(
            isNewlyRecorded = isNew,
            record = persisted.toDomain(),
            capReachedToday = evaluated.capReachedToday,
            diminishedRewardApplied = evaluated.diminishedRewardApplied
        )
    }

    suspend fun reconcileServerSyncBatch(
        ownerUserId: String,
        response: NetworkGameSyncBatchResponseDto
    ) {
        if (ownerUserId.isBlank()) return
        for (item in response.results) {
            val canonical = item.gameType == GameType.MEMORY_MATRIX.name || item.gameType == GameType.MATH_SPEED.name
            val updated = gameRecordDao.applyServerVerifiedResult(
                sessionId = item.sessionId,
                ownerUserId = ownerUserId,
                gameType = item.gameType,
                score = item.score,
                maxScore = item.maxScore,
                accuracyPercent = item.accuracyPercent,
                xpEarned = item.xpEarned,
                coinsEarned = item.coinsEarned,
                playedAt = item.playedAt,
                dayKeyUtc = item.dayKeyUtc,
                isVerified = item.isVerified,
                recordType = item.recordType,
                difficulty = item.difficulty.takeIf { canonical },
                ageGroup = item.ageGroup.takeIf { canonical },
                mistakesCount = item.mistakesCount,
                correctCount = item.correctCount.takeIf { canonical },
                totalCount = item.totalCount.takeIf { canonical },
                durationSeconds = item.durationSeconds.takeIf { canonical },
                comboPeak = item.comboPeak.takeIf { canonical }
            )
            // A restored queue may no longer match the game stored in Room. Abort
            // the transaction before the worker retires either game's answers.
            if (updated == 0) {
                check(gameRecordDao.getRecord(item.sessionId, ownerUserId) == null) {
                    "Acknowledgement belongs to a different game"
                }
            }
        }
    }

    /**
     * Self-healing recovery: checks local records that failed initial insertion into sync queue
     * and enqueues them before pushing.
     */
    private suspend fun recoverMissingQueuedItems(ownerUserId: String) {
        val syncMgr = offlineSyncManager ?: return
        val pendingRecords = gameRecordDao.getPendingInsertRecords(ownerUserId)
        val alreadyQueued = if (pendingRecords.any { it.syncStatus == GameSyncStatus.QUEUED_FOR_SYNC.code })
            syncMgr.queuedGameSessionIdsForOwner(ownerUserId) else emptySet()
        for (rec in pendingRecords) {
            if (rec.syncStatus == GameSyncStatus.QUEUED_FOR_SYNC.code && rec.sessionId in alreadyQueued) continue
            val durable = rec.gameType == GameType.MEMORY_MATRIX.name || rec.gameType == GameType.MATH_SPEED.name
            val payloadJson = rec.pendingPayloadJson ?: rec.mathSyncPayload ?: JSONObject().apply {
                put("sessionId", rec.sessionId)
                put("gameType", rec.gameType)
                put("difficulty", rec.difficulty)
                put("ageGroup", rec.ageGroup)
                put("correctCount", rec.correctCount)
                put("totalCount", rec.totalCount)
                put("mistakesCount", rec.mistakesCount ?: (rec.totalCount - rec.correctCount).coerceAtLeast(0))
                put("durationSeconds", rec.durationSeconds)
                put("comboPeak", rec.comboPeak)
                put("playedAt", rec.playedAt)
                put("recordType", if (durable) "TRAINING" else rec.recordType)
                put("items", JSONArray())
            }.toString()
            val enqRes = if (durable)
                syncMgr.enqueueGameSessionForOwner(ownerUserId, payloadJson)
            else syncMgr.enqueueOfflineAction("GAME_SESSION_RECORD", payloadJson)
            if (enqRes is RtiqaResult.Success) {
                gameRecordDao.updateSyncStatus(ownerUserId, rec.sessionId, GameSyncStatus.QUEUED_FOR_SYNC.code)
            } else if (durable) {
                error("Unable to recover a pending game round")
            }
        }
    }

    /**
     * Pushes any pending queued game rounds and refreshes cloud-verified game history & totals
     * for [ownerUserId], preserving account isolation if the active session changes mid-flight.
     */
    suspend fun syncWithServer(
        ownerUserId: String,
        isActiveOwnerStillValid: suspend () -> Boolean = { true }
    ): RtiqaResult<Pair<Int, Int>> {
        if (ownerUserId.isBlank() || offlineSyncManager == null || apiService == null) {
            return RtiqaResult.Error(RtiqaError.AuthError("Cloud sync requires an authenticated account"))
        }
        return try {
            if (!isActiveOwnerStillValid()) return RtiqaResult.Error(RtiqaError.AuthError("Game owner changed"))
            recoverMissingQueuedItems(ownerUserId)
            if (!isActiveOwnerStillValid()) return RtiqaResult.Error(RtiqaError.AuthError("Game owner changed"))

            when (val pushResult = offlineSyncManager.syncPendingItemsNow()) {
                is RtiqaResult.Error -> return pushResult
                else -> Unit
            }
            if (!isActiveOwnerStillValid()) {
                return RtiqaResult.Error(RtiqaError.AuthError("Session changed during sync"))
            }

            val session = offlineSyncManager.gameSyncSession(ownerUserId)
                ?: return RtiqaResult.Error(RtiqaError.AuthError("Session changed before history sync"))
            val historyResponse = apiService.getGameRecords(session, limit = 50)
            if (!historyResponse.isSuccessful) {
                val code = historyResponse.code()
                return if (code == 401 || code == 403) {
                    RtiqaResult.Error(RtiqaError.AuthError("Unauthorized (HTTP $code)"))
                } else {
                    RtiqaResult.Error(RtiqaError.NetworkError("Failed fetching game history (HTTP $code)", statusCode = code))
                }
            }
            val body = historyResponse.body()
                ?: return RtiqaResult.Error(RtiqaError.NetworkError("Empty game history response"))

            if (!isActiveOwnerStillValid() || offlineSyncManager.gameSyncSession(ownerUserId)?.id != session.id) {
                return RtiqaResult.Error(RtiqaError.AuthError("Session changed during history sync"))
            }

            for (rec in body.records) {
                gameRecordDao.mergeHistoryRecord(
                    GameRecordEntity(
                        sessionId = rec.sessionId,
                        ownerUserId = ownerUserId,
                        gameType = rec.gameType,
                        difficulty = rec.difficulty,
                        ageGroup = rec.ageGroup,
                        score = rec.score,
                        maxScore = rec.maxScore,
                        mistakesCount = rec.mistakesCount,
                        correctCount = rec.correctCount,
                        totalCount = rec.totalCount,
                        accuracyPercent = rec.accuracyPercent,
                        xpEarned = rec.xpEarned,
                        coinsEarned = rec.coinsEarned,
                        durationSeconds = rec.durationSeconds,
                        comboPeak = rec.comboPeak,
                        playedAt = rec.playedAt,
                        dayKeyUtc = rec.dayKeyUtc,
                        syncStatus = GameSyncStatus.SYNCED.code,
                        isVerified = rec.isVerified,
                        recordType = rec.recordType
                    )
                )
            }
            RtiqaResult.Success(body.totalXp to body.totalCoins)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.SyncError("Game cloud sync failed", e))
        }
    }

    private fun GameRecordEntity.toDomain(): GameScoreRecord = GameScoreRecord(
        sessionId = sessionId,
        gameType = runCatching { GameType.valueOf(gameType) }.getOrDefault(GameType.MATH_SPEED),
        difficulty = runCatching { GameDifficulty.valueOf(difficulty) }.getOrDefault(GameDifficulty.MEDIUM),
        ageGroup = AgeGroup.fromCode(ageGroup),
        score = score,
        maxScore = maxScore,
        correctCount = correctCount,
        totalCount = totalCount,
        accuracyPercent = accuracyPercent,
        xpEarned = xpEarned,
        coinsEarned = coinsEarned,
        durationSeconds = durationSeconds,
        comboPeak = comboPeak,
        timestamp = playedAt,
        syncStatus = GameSyncStatus.fromCode(syncStatus),
        isVerified = isVerified,
        recordType = recordType,
        mistakesCount = mistakesCount
    )

    companion object {
        fun computeConsecutiveDays(daysDesc: List<String>, todayUtc: String): Int {
            if (daysDesc.isEmpty()) return 0
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val dayMs = 86_400_000L
            val todayEpochDay = (fmt.parse(todayUtc)?.time ?: return 0) / dayMs
            val epochDays = daysDesc.mapNotNull { runCatching { (fmt.parse(it)?.time ?: return@mapNotNull null) / dayMs }.getOrNull() }
                .distinct()
                .sortedDescending()
            if (epochDays.isEmpty()) return 0
            // Streak stays active if played today or yesterday.
            if (epochDays.first() < todayEpochDay - 1) return 0
            var streak = 1
            for (i in 0 until epochDays.lastIndex) {
                if (epochDays[i] - epochDays[i + 1] == 1L) {
                    streak++
                } else {
                    break
                }
            }
            return streak
        }
    }
}
