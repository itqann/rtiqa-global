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
        val now = currentTimeMillisProvider()
        val dayKey = currentUtcDayKey(now)
        val todayXp = gameRecordDao.getTodayXp(ownerUserId, dayKey)
        val todaySameGameCount = gameRecordDao.getTodayGameCount(ownerUserId, submission.gameType.name, dayKey)

        val scoringSubmission = if (submission.gameType == GameType.MATH_SPEED && !isAuthenticated)
            submission.copy(recordType = "TRAINING") else submission
        val evaluated = GameScoringEngine.evaluate(
            submission = scoringSubmission,
            todayXpAlreadyEarned = todayXp,
            todayRoundsForSameGame = todaySameGameCount
        )

        val totalSafe = submission.totalCount.coerceAtLeast(1)
        val correctSafe = submission.correctCount.coerceIn(0, totalSafe)
        val mistakesSafe = submission.mistakesCount.coerceAtLeast(0)
        val durationSafe = submission.durationSeconds.coerceAtLeast(0)
        val comboSafe = submission.comboPeak.coerceIn(0, correctSafe)

        val durableMath = isAuthenticated && submission.gameType == GameType.MATH_SPEED
        val initialSyncStatus = when {
            durableMath -> GameSyncStatus.QUEUED_PENDING_INSERT
            isAuthenticated -> GameSyncStatus.QUEUED_FOR_SYNC
            else -> GameSyncStatus.LOCAL_ONLY
        }
        val initialRecordType = if (submission.gameType == GameType.MATH_SPEED) evaluated.recordType else submission.recordType
        val initialIsVerified = if (submission.gameType == GameType.MATH_SPEED) false else evaluated.isVerified

        val provisionalEntity = GameRecordEntity(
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
            recordType = initialRecordType
        )

        // Store the payload in the SAME atomic Room insert as the math record. A crash
        // between this database and the core sync queue cannot discard the answer evidence.
        val entity = if (durableMath) provisionalEntity.copy(
            mathSyncPayload = buildSyncPayload(provisionalEntity, mistakesSafe, submission.items)
        ) else provisionalEntity

        // Atomic primary-key deduplication: rowId == -1L means this sessionId was already recorded.
        val rowId = gameRecordDao.insertRecordIfAbsent(entity)
        val isNew = rowId != -1L

        val syncMgr = offlineSyncManager
        if (durableMath && syncMgr != null) {
            val persisted = requireNotNull(gameRecordDao.findOwnedRecord(entity.sessionId, ownerUserId)) {
                "Math round session does not belong to the active owner"
            }
            if (persisted.mathSyncPayload != null && persisted.syncStatus != GameSyncStatus.SYNCED.code) {
                val queued = syncMgr.enqueueMathRoundForOwner(ownerUserId, persisted.mathSyncPayload)
                if (queued is RtiqaResult.Success) gameRecordDao.markMathQueued(entity.sessionId, ownerUserId)
            }
        } else if (isNew && isAuthenticated && syncMgr != null) {
            // Build verifiable telemetry payload
            val itemsArray = JSONArray()
            for (item in submission.items) {
                itemsArray.put(
                    JSONObject().apply {
                        put("itemId", item.itemId)
                        put("selectedAnswer", item.selectedAnswer)
                        put("isCorrect", item.isCorrect)
                        put("responseTimeMs", item.responseTimeMs)
                    }
                )
            }

            val payloadJson = JSONObject().apply {
                put("sessionId", entity.sessionId)
                put("gameType", entity.gameType)
                put("difficulty", entity.difficulty)
                put("ageGroup", entity.ageGroup)
                put("correctCount", entity.correctCount)
                put("totalCount", entity.totalCount)
                put("mistakesCount", mistakesSafe)
                put("durationSeconds", entity.durationSeconds)
                put("comboPeak", entity.comboPeak)
                put("playedAt", entity.playedAt)
                put("recordType", entity.recordType)
                put("items", itemsArray)
            }.toString()

            val enqueueResult = runCatching {
                syncMgr.enqueueOfflineAction("GAME_SESSION_RECORD", payloadJson)
            }.getOrElse { RtiqaResult.Error(RtiqaError.DatabaseError("Enqueue threw exception", it)) }

            if (enqueueResult is RtiqaResult.Error) {
                // Initial enqueue failed: mark as QUEUED_PENDING_INSERT so syncWithServer knows it is NOT yet in syncDao and will re-enqueue it.
                gameRecordDao.updateSyncStatus(entity.sessionId, ownerUserId, GameSyncStatus.QUEUED_PENDING_INSERT.code)
                RtiqaLog.w(tag, "Initial offline queue insertion failed for ${entity.sessionId}, marked for self-healing: $enqueueResult")
            }
        }

        return GameSubmissionResult(
            isNewlyRecorded = isNew,
            record = if (submission.gameType == GameType.MATH_SPEED) {
                requireNotNull(gameRecordDao.findOwnedRecord(entity.sessionId, ownerUserId)).toDomain()
            } else entity.toDomain(),
            capReachedToday = evaluated.capReachedToday,
            diminishedRewardApplied = evaluated.diminishedRewardApplied
        )
    }

    private fun buildSyncPayload(record: GameRecordEntity, mistakes: Int, items: List<GameItemTelemetry>): String =
        JSONObject().apply {
            put("sessionId", record.sessionId)
            put("gameType", record.gameType)
            put("difficulty", record.difficulty)
            put("ageGroup", record.ageGroup)
            put("correctCount", record.correctCount)
            put("totalCount", record.totalCount)
            put("mistakesCount", mistakes)
            put("durationSeconds", record.durationSeconds)
            put("comboPeak", record.comboPeak)
            put("playedAt", record.playedAt)
            put("recordType", record.recordType)
            put("items", JSONArray().apply {
                items.forEach { item -> put(JSONObject().apply {
                    put("itemId", item.itemId)
                    put("selectedAnswer", item.selectedAnswer)
                    put("isCorrect", item.isCorrect)
                    put("responseTimeMs", item.responseTimeMs)
                }) }
            })
        }.toString()

    suspend fun reconcileServerSyncBatch(
        ownerUserId: String,
        response: NetworkGameSyncBatchResponseDto
    ) {
        if (ownerUserId.isBlank()) return
        for (item in response.results) {
            if (item.gameType == GameType.MATH_SPEED.name) {
                gameRecordDao.acknowledgeMathRecord(
                    sessionId = item.sessionId, ownerUserId = ownerUserId, score = item.score,
                    maxScore = item.maxScore, correctCount = item.correctCount, totalCount = item.totalCount,
                    accuracyPercent = item.accuracyPercent, xpEarned = item.xpEarned, coinsEarned = item.coinsEarned,
                    durationSeconds = item.durationSeconds, comboPeak = item.comboPeak, playedAt = item.playedAt,
                    dayKeyUtc = item.dayKeyUtc, isVerified = item.isVerified, recordType = item.recordType
                )
                continue
            }
            gameRecordDao.applyServerVerifiedResult(
                sessionId = item.sessionId,
                ownerUserId = ownerUserId,
                score = item.score,
                maxScore = item.maxScore,
                accuracyPercent = item.accuracyPercent,
                xpEarned = item.xpEarned,
                coinsEarned = item.coinsEarned,
                playedAt = item.playedAt,
                dayKeyUtc = item.dayKeyUtc,
                isVerified = item.isVerified,
                recordType = item.recordType
            )
        }
    }

    /**
     * Self-healing recovery: checks local records that failed initial insertion into sync queue
     * and enqueues them before pushing.
     */
    private suspend fun recoverMissingQueuedItems(ownerUserId: String): RtiqaResult.Error? {
        val syncMgr = offlineSyncManager ?: return null
        var mathFailure: RtiqaResult.Error? = null
        // Retry both pending and queued math records. The core queue may have been
        // cleared on logout, or a worker may have received an ack without an app reconciler.
        for (rec in gameRecordDao.getRecoverableMathRecords(ownerUserId)) {
            val original = rec.mathSyncPayload ?: continue
            val enqueued = syncMgr.enqueueMathRoundForOwner(ownerUserId, original)
            if (enqueued is RtiqaResult.Success) gameRecordDao.markMathQueued(rec.sessionId, ownerUserId)
            if (enqueued is RtiqaResult.Error) mathFailure = enqueued
        }
        val pendingRecords = runCatching { gameRecordDao.getPendingInsertRecords(ownerUserId) }.getOrDefault(emptyList())
        for (rec in pendingRecords) {
            if (rec.gameType == GameType.MATH_SPEED.name) {
                if (rec.mathSyncPayload != null) continue
                // Legacy pending rows never stored the original answers; don't claim verification.
                val legacy = buildSyncPayload(rec.copy(recordType = "TRAINING"),
                    (rec.totalCount - rec.correctCount).coerceAtLeast(0), emptyList())
                val result = syncMgr.enqueueMathRoundForOwner(ownerUserId, legacy)
                if (result is RtiqaResult.Success) gameRecordDao.markMathQueued(rec.sessionId, ownerUserId)
                if (result is RtiqaResult.Error) mathFailure = result
                continue
            }
            val payloadJson = JSONObject().apply {
                put("sessionId", rec.sessionId)
                put("gameType", rec.gameType)
                put("difficulty", rec.difficulty)
                put("ageGroup", rec.ageGroup)
                put("correctCount", rec.correctCount)
                put("totalCount", rec.totalCount)
                put("mistakesCount", 0)
                put("durationSeconds", rec.durationSeconds)
                put("comboPeak", rec.comboPeak)
                put("playedAt", rec.playedAt)
                put("recordType", rec.recordType)
                put("items", JSONArray())
            }.toString()
            val enqRes = syncMgr.enqueueOfflineAction("GAME_SESSION_RECORD", payloadJson)
            if (enqRes is RtiqaResult.Success) {
                gameRecordDao.updateSyncStatus(rec.sessionId, ownerUserId, GameSyncStatus.QUEUED_FOR_SYNC.code)
            }
        }
        return mathFailure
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
            if (!isActiveOwnerStillValid()) return RtiqaResult.Error(RtiqaError.AuthError("Session changed before sync"))
            val recoveryFailure = recoverMissingQueuedItems(ownerUserId)
            if (!isActiveOwnerStillValid()) return RtiqaResult.Error(RtiqaError.AuthError("Session changed during queue recovery"))

            when (val pushResult = offlineSyncManager.syncPendingItemsNow()) {
                is RtiqaResult.Error -> return pushResult
                else -> Unit
            }
            if (!isActiveOwnerStillValid()) {
                return RtiqaResult.Error(RtiqaError.AuthError("Session changed during sync"))
            }

            // Existing queued items were given a chance to sync, but do not report
            // a successful math recovery if a durable outbox entry could not be queued.
            if (recoveryFailure != null) return recoveryFailure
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
        recordType = recordType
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
