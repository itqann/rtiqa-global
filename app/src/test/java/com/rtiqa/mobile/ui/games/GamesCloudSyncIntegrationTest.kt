package com.rtiqa.mobile.ui.games

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.core.data.sync.OfflineSyncManager
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.domain.repository.AuthRemoteDataSource
import com.rtiqa.core.domain.repository.RemoteAuthUser
import com.rtiqa.core.domain.repository.RemoteSyncDataSource
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.logging.RtiqaLogger
import com.rtiqa.core.network.api.AcademicClassDto
import com.rtiqa.core.network.api.AuthResponseDto
import com.rtiqa.core.network.api.ClassGradebookDto
import com.rtiqa.core.network.api.LessonCompletionResponseDto
import com.rtiqa.core.network.api.LessonProgressRequestDto
import com.rtiqa.core.network.api.LessonProgressResponseDto
import com.rtiqa.core.network.api.LoginRequestDto
import com.rtiqa.core.network.api.NetworkAiGenerateRequest
import com.rtiqa.core.network.api.NetworkAiGenerateResponse
import com.rtiqa.core.network.api.NetworkBookmarkActionResponseDto
import com.rtiqa.core.network.api.NetworkChildSafetyDto
import com.rtiqa.core.network.api.NetworkCourseDto
import com.rtiqa.core.network.api.NetworkCourseUnitDto
import com.rtiqa.core.network.api.NetworkCreateCourseRequestDto
import com.rtiqa.core.network.api.NetworkCreateLessonRequestDto
import com.rtiqa.core.network.api.NetworkCreateUnitRequestDto
import com.rtiqa.core.network.api.NetworkCurriculumFrameworkDto
import com.rtiqa.core.network.api.NetworkDeleteAccountResponseDto
import com.rtiqa.core.network.api.NetworkEnrollResponseDto
import com.rtiqa.core.network.api.NetworkGameBestScoreSummaryDto
import com.rtiqa.core.network.api.NetworkGameHistoryRecordDto
import com.rtiqa.core.network.api.NetworkGameHistoryResponseDto
import com.rtiqa.core.network.api.NetworkGameSyncBatchRequestDto
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.core.network.api.NetworkGameSyncedSessionResultDto
import com.rtiqa.core.network.api.NetworkLearningPathDto
import com.rtiqa.core.network.api.NetworkLearningRecommendationDto
import com.rtiqa.core.network.api.NetworkLearningResumeDto
import com.rtiqa.core.network.api.NetworkLessonDto
import com.rtiqa.core.network.api.NetworkSaveResumeRequestDto
import com.rtiqa.core.network.api.NetworkSkillMasteryDto
import com.rtiqa.core.network.api.NetworkSyncPayloadDto
import com.rtiqa.core.network.api.NetworkSyncResponseDto
import com.rtiqa.core.network.api.NetworkTeamRegistrationRequestDto
import com.rtiqa.core.network.api.NetworkTeamRegistrationResponseDto
import com.rtiqa.core.network.api.NetworkTournamentCertificateDto
import com.rtiqa.core.network.api.NetworkTournamentDto
import com.rtiqa.core.network.api.NetworkTournamentLeaderboardDto
import com.rtiqa.core.network.api.NetworkTournamentQuestionDto
import com.rtiqa.core.network.api.NetworkTournamentRegisterResponseDto
import com.rtiqa.core.network.api.NetworkTournamentStageDto
import com.rtiqa.core.network.api.NetworkTournamentSubmitRequestDto
import com.rtiqa.core.network.api.NetworkTournamentSubmitResponseDto
import com.rtiqa.core.network.api.NetworkUserDataExportDto
import com.rtiqa.core.network.api.NetworkUserDto
import com.rtiqa.core.network.api.RegisterRequestDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.session.RestSessionStore
import com.rtiqa.core.security.SecurityManager
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.repository.UserRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GamesCloudSyncIntegrationTest {

    private lateinit var db: RtiqaDatabase
    private lateinit var syncDao: InMemorySyncDao
    private lateinit var sessionStore: MutableSessionStore
    private lateinit var securityManager: MutableSecurityManager

    @Before
    fun setUp() {
        RtiqaLog.initialize(object : RtiqaLogger {
            override fun d(tag: String, message: String) {}
            override fun i(tag: String, message: String) {}
            override fun w(tag: String, message: String, throwable: Throwable?) {}
            override fun e(tag: String, message: String, throwable: Throwable?) {}
        })
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        syncDao = InMemorySyncDao()
        sessionStore = MutableSessionStore("user_a", "sess_a", "jwt_a")
        securityManager = MutableSecurityManager("user_a")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `offline game round queues without client rewards, reconciles server outcome on reconnect, and isolates switched accounts`() = runBlocking {
        var offline = true
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                if (offline) throw IOException("No network")
                // Authoritative server returns different XP/coins than client optimistic calculation
                // (e.g., server enforced prior same-day rounds cap -> XP 30 instead of 150, coins 2).
                val results = request.rounds.map { r ->
                    NetworkGameSyncedSessionResultDto(
                        sessionId = r.sessionId,
                        gameType = r.gameType,
                        difficulty = r.difficulty,
                        ageGroup = r.ageGroup,
                        newlyRecorded = true,
                        score = 840,
                        maxScore = 1000,
                        correctCount = r.correctCount,
                        totalCount = r.totalCount,
                        mistakesCount = r.mistakesCount,
                        durationSeconds = r.durationSeconds,
                        comboPeak = r.comboPeak,
                        accuracyPercent = 88,
                        xpEarned = 30,
                        coinsEarned = 2,
                        capReachedToday = false,
                        diminishedRewardApplied = true,
                        dayKeyUtc = "2026-12-17",
                        playedAt = 1_770_000_000_000L
                    )
                }
                return Response.success(
                    NetworkGameSyncBatchResponseDto(
                        success = true,
                        results = results,
                        totalXp = 330,
                        totalCoins = 12,
                        todayGameXp = 30,
                        syncedAt = 1_770_000_005_000L
                    )
                )
            }

            override suspend fun getGameRecords(session: com.rtiqa.core.network.api.GameSyncSession, limit: Int): Response<NetworkGameHistoryResponseDto> {
                if (offline) throw IOException("No network")
                val owner = securityManager.userId
                return if (owner == "user_a") {
                    Response.success(
                        NetworkGameHistoryResponseDto(
                            totalXp = 330,
                            totalCoins = 12,
                            todayGameXp = 30,
                            totalRounds = 1,
                            streakDays = 1,
                            statsByGame = listOf(NetworkGameBestScoreSummaryDto("MATH_SPEED", 840, 1)),
                            records = listOf(
                                NetworkGameHistoryRecordDto(
                                    sessionId = "round_offline_a1",
                                    gameType = "MATH_SPEED",
                                    difficulty = "MEDIUM",
                                    ageGroup = "JUNIORS",
                                    score = 840,
                                    maxScore = 1000,
                                    correctCount = 7,
                                    totalCount = 8,
                                    mistakesCount = 1,
                                    accuracyPercent = 88,
                                    xpEarned = 30,
                                    coinsEarned = 2,
                                    durationSeconds = 35,
                                    comboPeak = 4,
                                    playedAt = 1_770_000_000_000L,
                                    dayKeyUtc = "2026-12-17"
                                )
                            )
                        )
                    )
                } else {
                    Response.success(
                        NetworkGameHistoryResponseDto(
                            totalXp = 900,
                            totalCoins = 44,
                            todayGameXp = 95,
                            totalRounds = 1,
                            streakDays = 4,
                            statsByGame = listOf(NetworkGameBestScoreSummaryDto("LOGIC_PUZZLE", 950, 1)),
                            records = listOf(
                                NetworkGameHistoryRecordDto(
                                    sessionId = "round_cloud_b1",
                                    gameType = "LOGIC_PUZZLE",
                                    difficulty = "HARD",
                                    ageGroup = "TEENS_ADULTS",
                                    score = 950,
                                    maxScore = 1000,
                                    correctCount = 5,
                                    totalCount = 5,
                                    mistakesCount = 0,
                                    accuracyPercent = 100,
                                    xpEarned = 95,
                                    coinsEarned = 8,
                                    durationSeconds = 45,
                                    comboPeak = 5,
                                    playedAt = 1_770_000_100_000L,
                                    dayKeyUtc = "2026-12-17"
                                )
                            )
                        )
                    )
                }
            }
        }

        val offlineSyncManager = OfflineSyncManager(
            apiService = api,
            courseDao = NoopCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStore,
            securityManager = securityManager
        )
        val userRepo = UserRepository(
            userProfileDao = db.userProfileDao(),
            authDataSource = object : AuthRemoteDataSource {
                override suspend fun login(email: String, pass: String): RtiqaResult<RemoteAuthUser> = error("unused")
                override suspend fun register(name: String, email: String, pass: String): RtiqaResult<RemoteAuthUser> = error("unused")
                override suspend fun resetPassword(email: String): RtiqaResult<Unit> = RtiqaResult.Success(Unit)
                override suspend fun logout(): RtiqaResult<Unit> = RtiqaResult.Success(Unit)
                override suspend fun getCurrentUserId(): String = securityManager.userId
            },
            syncDataSource = object : RemoteSyncDataSource {
                override fun isAvailable() = true
                override suspend fun syncUserProfileToCloud(profile: com.rtiqa.core.domain.model.UserProfile) = RtiqaResult.Success(Unit)
                override suspend fun fetchUserProfileFromCloud(userId: String) = RtiqaResult.Success(null)
                override suspend fun syncCourseProgressToCloud(userId: String, courseId: String, progressPercent: Float, completedLessonsCount: Int) = RtiqaResult.Success(Unit)
                override suspend fun syncQuizResultToCloud(userId: String, quizId: String, score: Int, totalQuestions: Int) = RtiqaResult.Success(Unit)
                override suspend fun syncUserSettingsToCloud(userId: String, darkTheme: Boolean, notificationsEnabled: Boolean, offlineMode: Boolean) = RtiqaResult.Success(Unit)
                override suspend fun pushSyncPayload(collection: String, documentId: String, payload: Map<String, Any>) = RtiqaResult.Success(Unit)
            }
        )
        val gameRepo = GameProgressRepository(
            gameRecordDao = db.gameRecordDao(),
            offlineSyncManager = offlineSyncManager,
            apiService = api,
            currentTimeMillisProvider = { 1_770_000_000_000L }
        )

        offlineSyncManager.setGameSyncReconciler { ownerId, response ->
            gameRepo.reconcileServerSyncBatch(ownerId, response)
            userRepo.applyAuthoritativeRewards(ownerId, response.totalXp, response.totalCoins)
        }

        // 1. User A plays while offline
        val localResult = gameRepo.submitCompletedRound(
            ownerUserId = "user_a",
            isAuthenticated = true,
            submission = GameRoundSubmission(
                sessionId = "round_offline_a1",
                gameType = GameType.MATH_SPEED,
                difficulty = GameDifficulty.MEDIUM,
                ageGroup = AgeGroup.JUNIORS,
                correctCount = 7,
                totalCount = 8,
                mistakesCount = 1,
                durationSeconds = 35,
                comboPeak = 4
            )
        )
        assertTrue(localResult.isNewlyRecorded)
        assertEquals(GameSyncStatus.QUEUED_FOR_SYNC, localResult.record.syncStatus)
        assertEquals(1, syncDao.items.size)
        // Optimistic UI adds local XP/coins; payload queued to server strips xpEarned/coinsEarned
        val queuedPayload = syncDao.items[0].payloadJson
        assertTrue(!queuedPayload.contains("xpEarned"))
        assertTrue(!queuedPayload.contains("coinsEarned"))
        userRepo.syncAuthoritativeProfile("user_a", "User A", "a@rtiqa.com", totalXp = 300, totalCoins = 10, streakDays = 1)
        userRepo.addRewards(localResult.record.xpEarned, localResult.record.coinsEarned)

        // Attempt sync while disconnected: stays queued cleanly
        assertTrue(gameRepo.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertEquals(1, gameRepo.observePendingSyncCount("user_a").first())

        // 2. Network reconnects: sync flushes queue and reconciles server-authoritative values
        offline = false
        val syncOutcome = gameRepo.syncWithServer("user_a")
        assertTrue(syncOutcome is RtiqaResult.Success)
        assertEquals(0, syncDao.items.size)
        assertEquals(0, gameRepo.observePendingSyncCount("user_a").first())

        val userARecords = gameRepo.observeRecentRecords("user_a").first()
        assertEquals(1, userARecords.size)
        assertEquals(GameSyncStatus.SYNCED, userARecords[0].syncStatus)
        assertEquals(840, userARecords[0].score)
        assertEquals(30, userARecords[0].xpEarned)
        assertEquals(2, userARecords[0].coinsEarned)

        // Local profile matches exact authoritative server totals (330 XP, 12 coins), NOT optimistic drift
        val profileA = userRepo.userProfile.first()
        assertEquals("user_a", profileA.id)
        assertEquals(330, profileA.xp)
        assertEquals(12, profileA.coins)

        // 3. Switch account to User B: zero cross-account record or profile coin leakage
        syncDao.clearAll()
        sessionStore.switch("user_b", "sess_b", "jwt_b")
        securityManager.userId = "user_b"
        val userBSync = gameRepo.syncWithServer("user_b")
        assertTrue(userBSync is RtiqaResult.Success)
        val (bXp, bCoins) = (userBSync as RtiqaResult.Success).data
        userRepo.syncAuthoritativeProfile("user_b", "User B", "b@rtiqa.com", bXp, bCoins, streakDays = 4)

        val userBRecords = gameRepo.observeRecentRecords("user_b").first()
        assertEquals(1, userBRecords.size)
        assertEquals("round_cloud_b1", userBRecords[0].sessionId)
        assertEquals(GameType.LOGIC_PUZZLE, userBRecords[0].gameType)

        val profileB = userRepo.userProfile.first()
        assertEquals("user_b", profileB.id)
        assertEquals(900, profileB.xp)
        assertEquals(44, profileB.coins)

        // 4. Logout to guest must clear User B's profile row
        securityManager.userId = ""
        userRepo.clearAuthenticatedProfiles()
        val guestProfile = userRepo.userProfile.first()
        assertEquals("", guestProfile.id)
        assertEquals(0, guestProfile.coins)
    }

    @Test
    fun `reconciliation failure protects sync queue from premature deletion and failed enqueues are self-healed`() = runBlocking {
        var failReconciliation = true
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                val results = request.rounds.map { r ->
                    NetworkGameSyncedSessionResultDto(
                        sessionId = r.sessionId,
                        gameType = r.gameType,
                        difficulty = r.difficulty,
                        ageGroup = r.ageGroup,
                        newlyRecorded = true,
                        score = 800,
                        maxScore = 1000,
                        correctCount = r.correctCount,
                        totalCount = r.totalCount,
                        mistakesCount = r.mistakesCount,
                        durationSeconds = r.durationSeconds,
                        comboPeak = r.comboPeak,
                        accuracyPercent = 80,
                        xpEarned = 25,
                        coinsEarned = 2,
                        capReachedToday = false,
                        diminishedRewardApplied = false,
                        dayKeyUtc = "2026-12-17",
                        playedAt = 1_770_000_000_000L,
                        isVerified = (r.recordType == "VERIFIED_ACHIEVEMENT"),
                        recordType = r.recordType
                    )
                }
                return Response.success(
                    NetworkGameSyncBatchResponseDto(
                        success = true,
                        results = results,
                        totalXp = 25,
                        totalCoins = 2,
                        todayGameXp = 25,
                        syncedAt = 1_770_000_005_000L
                    )
                )
            }

            override suspend fun getGameRecords(session: com.rtiqa.core.network.api.GameSyncSession, limit: Int): Response<NetworkGameHistoryResponseDto> =
                Response.success(
                    NetworkGameHistoryResponseDto(
                        totalXp = 25,
                        totalCoins = 2,
                        todayGameXp = 25,
                        totalRounds = 1,
                        streakDays = 1,
                        statsByGame = emptyList(),
                        records = emptyList()
                    )
                )
        }

        val offlineSyncManager = OfflineSyncManager(
            apiService = api,
            courseDao = NoopCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStore,
            securityManager = securityManager
        )
        val gameRepo = GameProgressRepository(
            gameRecordDao = db.gameRecordDao(),
            offlineSyncManager = offlineSyncManager,
            apiService = api,
            currentTimeMillisProvider = { 1_770_000_000_000L }
        )

        offlineSyncManager.setGameSyncReconciler { ownerId, response ->
            if (failReconciliation) {
                throw IllegalStateException("Simulated local database write error during reconciliation")
            }
            gameRepo.reconcileServerSyncBatch(ownerId, response)
        }

        // 1. Submit a verified round
        val submission = GameRoundSubmission(
            sessionId = "round_reconcile_guard_1",
            gameType = GameType.MATH_SPEED,
            difficulty = GameDifficulty.MEDIUM,
            ageGroup = AgeGroup.JUNIORS,
            correctCount = 5,
            totalCount = 5,
            mistakesCount = 0,
            durationSeconds = 20,
            comboPeak = 5,
            recordType = "VERIFIED_ACHIEVEMENT",
            items = listOf(GameItemTelemetry("5 + 5 = ?", "10", true, 2000L))
        )
        gameRepo.submitCompletedRound("user_a", true, submission)
        assertEquals(1, syncDao.items.size)

        // 2. Trigger sync while failReconciliation = true
        // The sync MUST fail due to local reconciliation error, and the item MUST NOT be deleted from syncDao!
        val failedSync = gameRepo.syncWithServer("user_a")
        assertTrue(failedSync is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size) // Preserved in sync queue!

        // 3. Now let local reconciliation succeed
        offlineSyncManager.setGameSyncReconciler(null)
        assertTrue(offlineSyncManager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        failReconciliation = false
        offlineSyncManager.setGameSyncReconciler { owner, response ->
            gameRepo.reconcileServerSyncBatch(owner, response)
        }
        val successSync = gameRepo.syncWithServer("user_a")
        assertTrue(successSync is RtiqaResult.Success)
        assertEquals(0, syncDao.items.size) // Deleted only AFTER successful reconciliation!
    }

    @Test
    fun `math outbox survives failed enqueue and session replacement without losing answer telemetry`() = runBlocking {
        var offline = true
        var incompleteAck = false
        var calls = 0
        var received: NetworkGameSyncBatchRequestDto? = null
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                calls++
                received = request
                if (offline) throw IOException("Offline")
                if (incompleteAck) return Response.success(NetworkGameSyncBatchResponseDto(
                    success = true, results = emptyList(), totalXp = 30, totalCoins = 2,
                    todayGameXp = 30, syncedAt = 1_770_000_005_000L))
                val result = request.rounds.single()
                return Response.success(NetworkGameSyncBatchResponseDto(
                    success = true,
                    results = listOf(NetworkGameSyncedSessionResultDto(
                        sessionId = result.sessionId, gameType = result.gameType, difficulty = result.difficulty,
                        ageGroup = result.ageGroup, newlyRecorded = true, score = 720, maxScore = 1000,
                        correctCount = 2, totalCount = 3, mistakesCount = 1, durationSeconds = 9, comboPeak = 1,
                        accuracyPercent = 67, xpEarned = 30, coinsEarned = 2, capReachedToday = false,
                        diminishedRewardApplied = false, dayKeyUtc = "2026-12-17", playedAt = 1_770_000_000_000L,
                        isVerified = true, recordType = "VERIFIED_ACHIEVEMENT")),
                    totalXp = 30, totalCoins = 2, todayGameXp = 30, syncedAt = 1_770_000_005_000L))
            }
            override suspend fun getGameRecords(session: com.rtiqa.core.network.api.GameSyncSession, limit: Int): Response<NetworkGameHistoryResponseDto> =
                Response.success(NetworkGameHistoryResponseDto(totalXp = 30, totalCoins = 2,
                    todayGameXp = 30, totalRounds = 1, streakDays = 1, statsByGame = emptyList(), records = emptyList()))
        }
        val manager = OfflineSyncManager(apiService = api, courseDao = NoopCourseDao(),
            syncDao = syncDao, syncMutex = Mutex(), sessionStore = sessionStore, securityManager = securityManager)
        fun newRepo() = GameProgressRepository(db.gameRecordDao(), manager, api, { 1_770_000_000_000L })
        val items = listOf(GameItemTelemetry("5 + 5 = ?", "10", true, 2100L),
            GameItemTelemetry("9 - 3 = ?", "5", false, 3300L), GameItemTelemetry("8 × 2 = ?", "16", true, 3600L))
        val round = GameRoundSubmission(sessionId = "math_durable_session_1", gameType = GameType.MATH_SPEED,
            difficulty = GameDifficulty.MEDIUM, ageGroup = AgeGroup.JUNIORS, correctCount = 2, totalCount = 3,
            mistakesCount = 1, durationSeconds = 9, comboPeak = 1, items = items)
        syncDao.failNextInsert = true
        val first = newRepo().submitCompletedRound("user_a", true, round)
        assertEquals(GameSyncStatus.QUEUED_PENDING_INSERT, first.record.syncStatus)
        assertTrue(syncDao.items.isEmpty())
        val saved = requireNotNull(db.gameRecordDao().getRecord(round.sessionId, "user_a"))
        val original = requireNotNull(saved.mathSyncPayload)
        assertTrue(original.contains("3300"))
        // A stale history response cannot retire the unsent payload for this owner,
        // nor may another account overwrite it by reusing the same round ID.
        val history = saved.copy(syncStatus = "SYNCED", score = 811, mathSyncPayload = null)
        db.gameRecordDao().mergeHistoryRecord(history)
        db.gameRecordDao().mergeHistoryRecord(history.copy(ownerUserId = "user_b"))
        assertEquals(original, db.gameRecordDao().getRecord(round.sessionId, "user_a")?.mathSyncPayload)
        assertEquals(811, db.gameRecordDao().getRecord(round.sessionId, "user_b")?.score)

        sessionStore.switch("user_b", "sess_b", "jwt_b")
        securityManager.userId = "user_b"
        assertTrue(manager.enqueueGameSessionForOwner("user_a", original) is RtiqaResult.Error)
        assertTrue(syncDao.items.isEmpty())
        assertTrue(newRepo().syncWithServer("user_a") { false } is RtiqaResult.Error)
        assertEquals(0, calls)
        assertTrue(db.gameRecordDao().getPendingInsertRecords("user_b").isEmpty())

        sessionStore.switch("user_a", "sess_a_new", "jwt_a_new")
        securityManager.userId = "user_a"
        val restored = newRepo()
        manager.setGameSyncReconciler { owner, response -> restored.reconcileServerSyncBatch(owner, response) }
        assertTrue(restored.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        val transmitted = requireNotNull(received).rounds.single()
        assertEquals(1, transmitted.mistakesCount)
        assertEquals(items.map { it.itemId }, transmitted.items.map { it.itemId })
        assertEquals(items.map { it.selectedAnswer }, transmitted.items.map { it.selectedAnswer })
        assertEquals(items.map { it.responseTimeMs }, transmitted.items.map { it.responseTimeMs })
        // Simulate queue loss after the record was marked queued, then recover again.
        syncDao.clearAll()
        assertTrue(restored.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertTrue(!restored.submitCompletedRound("user_a", true, round).isNewlyRecorded)
        assertEquals(1, syncDao.items.size)
        offline = false
        incompleteAck = true
        assertTrue(restored.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertEquals(original, db.gameRecordDao().getRecord(round.sessionId, "user_a")?.mathSyncPayload)
        incompleteAck = false
        // A fresh process without a result sink must not drop the queue after HTTP 200.
        manager.setGameSyncReconciler(null)
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        manager.setGameSyncReconciler { owner, response -> restored.reconcileServerSyncBatch(owner, response) }
        assertTrue(restored.syncWithServer("user_a") is RtiqaResult.Success)
        assertTrue(syncDao.items.isEmpty())
        val verified = requireNotNull(db.gameRecordDao().getRecord(round.sessionId, "user_a"))
        assertEquals(GameSyncStatus.SYNCED.code, verified.syncStatus)
        assertTrue(verified.mathSyncPayload == null)
        assertEquals(30, verified.xpEarned)
        assertTrue(db.gameRecordDao().getPendingInsertRecords("user_a").isEmpty())
        // Late duplicate cannot revert a synchronized row or enqueue another reward.
        val replay = restored.submitCompletedRound("user_a", true, round)
        assertTrue(!replay.isNewlyRecorded)
        assertEquals(GameSyncStatus.SYNCED, replay.record.syncStatus)
        assertTrue(syncDao.items.isEmpty())
    }

    @Test
    fun `long offline math backlog splits requests at actual UTF8 limit and acknowledges each session once`() = runBlocking {
        val adapter = com.rtiqa.core.network.RetrofitNetworkClient.createMoshi()
            .adapter(NetworkGameSyncBatchRequestDto::class.java)
        val requests = mutableListOf<NetworkGameSyncBatchRequestDto>()
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                requests.add(request)
                assertTrue(adapter.toJson(request).toByteArray(Charsets.UTF_8).size <= 32_768)
                return Response.success(NetworkGameSyncBatchResponseDto(success = true,
                    results = request.rounds.map { r ->
                        NetworkGameSyncedSessionResultDto(sessionId = r.sessionId, gameType = r.gameType,
                            difficulty = r.difficulty, ageGroup = r.ageGroup, newlyRecorded = true,
                            score = 900, maxScore = 1000, correctCount = r.correctCount, totalCount = r.totalCount,
                            mistakesCount = r.mistakesCount, durationSeconds = r.durationSeconds, comboPeak = r.comboPeak,
                            accuracyPercent = 100, xpEarned = 0, coinsEarned = 0, capReachedToday = true,
                            diminishedRewardApplied = false, dayKeyUtc = "2026-12-17", playedAt = 1_770_000_000_000L,
                            isVerified = true, recordType = "VERIFIED_ACHIEVEMENT")
                    }, totalXp = 600, totalCoins = 0, todayGameXp = 600, syncedAt = 1_770_000_005_000L))
            }
        }
        val manager = OfflineSyncManager(apiService = api, courseDao = NoopCourseDao(), syncDao = syncDao,
            syncMutex = Mutex(), sessionStore = sessionStore, securityManager = securityManager, allowedGames = setOf("MATH_SPEED"))
        val reconciled = mutableListOf<String>()
        manager.setGameSyncReconciler { owner, response ->
            assertEquals("user_a", owner)
            reconciled.addAll(response.results.map { it.sessionId })
        }
        val ids = (1..25).map { "math_backlog_session_$it" }
        for (id in ids) {
            val items = org.json.JSONArray()
            for (i in 1..10) items.put(org.json.JSONObject().apply {
                put("itemId", "(x ÷ 5) + 234 = ${234+i} → x = ?")
                put("selectedAnswer", (i * 5).toString())
                put("isCorrect", true); put("responseTimeMs", 3000)
            })
            val payload = org.json.JSONObject().apply {
                put("sessionId", id); put("gameType", "MATH_SPEED"); put("difficulty", "EXPERT")
                put("ageGroup", "TEENS_ADULTS"); put("correctCount", 10); put("totalCount", 10)
                put("mistakesCount", 0); put("durationSeconds", 30); put("comboPeak", 10)
                put("playedAt", 1_770_000_000_000L); put("recordType", "VERIFIED_ACHIEVEMENT")
                put("items", items)
            }.toString()
            assertTrue(manager.enqueueGameSessionForOwner("user_a", payload) is RtiqaResult.Success)
        }
        // A different game's backlog stays local and cannot block or leak into the math release.
        val otherPayload = org.json.JSONObject(syncDao.items.first().payloadJson)
            .put("sessionId", "memory_unreleased_001").put("gameType", "MEMORY_MATRIX").toString()
        assertTrue(manager.enqueueOfflineAction("GAME_SESSION_RECORD", otherPayload) is RtiqaResult.Success)
        // A legacy duplicate must not cause the whole batch to fail validation or remain queued.
        syncDao.items.add(syncDao.items.first().copy(id = "legacy-math-copy"))
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Success)
        assertTrue(requests.size > 1)
        assertEquals(ids.toSet(), requests.flatMap { it.rounds }.map { it.sessionId }.toSet())
        assertEquals(ids.size, requests.sumOf { it.rounds.size })
        assertEquals(requests.flatMap { it.rounds }.map { it.sessionId }, reconciled)
        assertEquals(1, syncDao.items.size)
        assertTrue(syncDao.items.single().payloadJson.contains("memory_unreleased_001"))
    }

    @Test
    fun `memory recovery retains exact attempts across enqueue failure and account switch`() = runBlocking {
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                throw IOException("Offline")
            }
        }
        val manager = OfflineSyncManager(
            apiService = api, courseDao = NoopCourseDao(), syncDao = syncDao,
            syncMutex = Mutex(), sessionStore = sessionStore, securityManager = securityManager
        )
        val repo = GameProgressRepository(db.gameRecordDao(), manager, api) { 1_770_000_000_000L }
        var round = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.KIDS).start()
        val wrong = round.deck.indices.first { round.deck[it].pairId != round.deck[0].pairId }
        round = round.tap(0).advance(1000).tap(wrong).advance(700)
        for (pair in round.deck.indices.groupBy { round.deck[it].pairId }.values) {
            round = round.tap(pair[0]).advance(1000).tap(pair[1])
        }
        val sub = round.submission("user_a")
        // Refuse enqueue if the active account changed after the round was created.
        securityManager.userId = "user_b"
        sessionStore.switch("user_b", "sess_b", "jwt_b")
        val saved = repo.submitCompletedRound("user_a", true, sub)
        assertEquals(GameSyncStatus.QUEUED_PENDING_INSERT, saved.record.syncStatus)
        assertTrue(syncDao.items.isEmpty())
        assertTrue(repo.observeRecentRecords("user_b").first().isEmpty())
        val stored = checkNotNull(db.gameRecordDao().getRecord(sub.sessionId, "user_a")?.pendingPayloadJson)
        val json = org.json.JSONObject(stored)
        assertEquals(1, json.getInt("mistakesCount"))
        assertEquals(5, json.getJSONArray("items").length())

        securityManager.userId = "user_a"
        sessionStore.switch("user_a", "sess_a", "jwt_a")
        assertTrue(repo.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertEquals(1, org.json.JSONObject(syncDao.items.single().payloadJson).getInt("mistakesCount"))
        assertEquals(5, org.json.JSONObject(syncDao.items.single().payloadJson).getJSONArray("items").length())
        // Recovering again must not create a second queued action or reward the round again.
        assertTrue(repo.syncWithServer("user_a") is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertTrue(!repo.submitCompletedRound("user_a", true, sub).isNewlyRecorded)
        assertEquals(1, repo.observeTotalCompletedCount("user_a").first())
    }

    @Test
    fun `memory reconciliation persists the canonical server metrics and clears recovered payload`() = runBlocking {
        val repo = GameProgressRepository(db.gameRecordDao(), currentTimeMillisProvider = { 1_770_000_000_000L })
        var round = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.KIDS).start()
        for (pair in round.deck.indices.groupBy { round.deck[it].pairId }.values) {
            round = round.tap(pair[0]).advance(1000).tap(pair[1])
        }
        val sub = round.submission("user_a")
        repo.submitCompletedRound("user_a", true, sub)
        val response = NetworkGameSyncBatchResponseDto(
            success = true,
            results = listOf(NetworkGameSyncedSessionResultDto(
                sessionId = sub.sessionId, gameType = "MEMORY_MATRIX", difficulty = "EASY", ageGroup = "KIDS",
                newlyRecorded = true, score = 0, maxScore = 1000, correctCount = 0, totalCount = 4,
                mistakesCount = 0, durationSeconds = 4, comboPeak = 0, accuracyPercent = 0,
                xpEarned = 0, coinsEarned = 0, capReachedToday = false, diminishedRewardApplied = false,
                dayKeyUtc = "2026-12-18", playedAt = 1_770_000_000_000L,
                isVerified = false, recordType = "TRAINING"
            )), totalXp = 0, totalCoins = 0, todayGameXp = 0, syncedAt = 1_770_000_000_000L
        )
        repo.reconcileServerSyncBatch("user_b", response)
        val pending = checkNotNull(db.gameRecordDao().getRecord(sub.sessionId, "user_a"))
        assertEquals(4, pending.correctCount)
        assertTrue(pending.pendingPayloadJson != null)
        repo.reconcileServerSyncBatch("user_a", response)
        val stored = checkNotNull(db.gameRecordDao().getRecord(sub.sessionId, "user_a"))
        assertEquals("SYNCED", stored.syncStatus)
        assertEquals(0, stored.correctCount)
        assertEquals(0, stored.comboPeak)
        assertEquals(0, stored.xpEarned)
        assertEquals(null, stored.pendingPayloadJson)
        assertTrue(repo.observeRecentRecords("user_b").first().isEmpty())
    }

    @Test
    fun `same session on two accounts preserves pending transcript and exact result outside the recent list`() = runBlocking {
        var clock = 1_770_000_000_000L
        val dao = db.gameRecordDao()
        val repo = GameProgressRepository(dao, currentTimeMillisProvider = { clock++ })
        var state = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.JUNIORS).start()
        for (pair in state.deck.indices.groupBy { state.deck[it].pairId }.values) {
            state = state.tap(pair[0]).advance(1000).tap(pair[1])
        }
        val sub = state.submission()
        val saved = repo.submitCompletedRound("user_a", true, sub)
        val first = checkNotNull(dao.getRecord(sub.sessionId, "user_a"))
        assertTrue(first.pendingPayloadJson != null)
        dao.mergeHistoryRecord(first.copy(ownerUserId = "user_b", score = 111,
            pendingPayloadJson = null, syncStatus = "SYNCED"))
        dao.mergeHistoryRecord(first.copy(score = 222, pendingPayloadJson = null, syncStatus = "SYNCED"))
        assertEquals(first, dao.getRecord(sub.sessionId, "user_a"))
        assertEquals(111, dao.getRecord(sub.sessionId, "user_b")?.score)
        repeat(26) { repo.submitCompletedRound("user_a", true, sub.copy(sessionId = "session-later-$it")) }
        assertTrue(repo.observeRecentRecords("user_a").first().none { it.sessionId == sub.sessionId })
        assertEquals(saved.record, repo.observeRecord("user_a", sub.sessionId).first())
        assertTrue(!repo.submitCompletedRound("user_a", true, sub).isNewlyRecorded)
    }

    @Test
    fun `practice rounds do not consume the five full memory rewards`() = runBlocking {
        val repo = GameProgressRepository(db.gameRecordDao(), currentTimeMillisProvider = { 1_770_000_000_000L })
        val sub = GameRoundSubmission("memory-verified", GameType.MEMORY_MATRIX, GameDifficulty.EASY,
            AgeGroup.KIDS, 4, 4, 0, 12, 4)
        repeat(6) {
            val practice = repo.submitCompletedRound("guest", false,
                sub.copy(sessionId = "practice-$it", recordType = "TRAINING"))
            assertEquals(0, practice.record.coinsEarned)
        }
        repeat(6) {
            val result = repo.submitCompletedRound("guest", false, sub.copy(sessionId = "verified-$it"))
            assertEquals(it == 5, result.diminishedRewardApplied)
        }
    }

    @Test
    fun `upgrade keeps queued version four payloads and opens a separate row for another owner`() {
        val sql = db.openHelper.writableDatabase
        // Recreate only the game table in this test's disposable in-memory database.
        sql.execSQL("DROP TABLE game_records")
        RtiqaDatabase.MIGRATION_1_2.migrate(sql)
        RtiqaDatabase.MIGRATION_2_3.migrate(sql)
        sql.execSQL("ALTER TABLE game_records ADD COLUMN pendingPayloadJson TEXT")
        sql.execSQL("""
            INSERT INTO game_records VALUES ('round001','a','MEMORY_MATRIX','EASY','KIDS',
                861,1000,4,4,57,41,5,22,2,1,'2026-12-18','QUEUED_FOR_SYNC',0,'VERIFIED_ACHIEVEMENT','payload')
        """.trimIndent())
        RtiqaDatabase.MIGRATION_4_7.migrate(sql)
        sql.query("SELECT pendingPayloadJson, mistakesCount, score FROM game_records WHERE ownerUserId = 'a'").use {
            assertTrue(it.moveToFirst())
            assertEquals("payload", it.getString(0))
            assertTrue(it.isNull(1))
            assertEquals(861, it.getInt(2))
        }
        sql.execSQL("""
            INSERT INTO game_records VALUES ('round001','b','MEMORY_MATRIX','EASY','KIDS',
                0,1000,0,4,0,0,0,7,0,2,'2026-12-18','SYNCED',0,'TRAINING',NULL,3,NULL)
        """.trimIndent())
        sql.query("SELECT COUNT(*) FROM game_records WHERE sessionId = 'round001'").use {
            assertTrue(it.moveToFirst())
            assertEquals(2, it.getInt(0))
        }
    }

    @Test
    fun `mixed game batch requires one matching response per game before clearing both payloads`() = runBlocking {
        var wrongType = true
        val api = object : StubRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto,
                session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> {
                assertEquals(setOf("MATH_SPEED", "MEMORY_MATRIX"), request.rounds.map { it.gameType }.toSet())
                return Response.success(NetworkGameSyncBatchResponseDto(success = true,
                    results = request.rounds.map { r ->
                        NetworkGameSyncedSessionResultDto(sessionId = r.sessionId, gameType = if (wrongType) "MATH_SPEED" else r.gameType,
                            difficulty = r.difficulty, ageGroup = r.ageGroup, newlyRecorded = true,
                            score = 900, maxScore = 1000, correctCount = r.correctCount, totalCount = r.totalCount,
                            mistakesCount = r.mistakesCount, durationSeconds = r.durationSeconds, comboPeak = r.comboPeak,
                            accuracyPercent = 100, xpEarned = 0, coinsEarned = 0, capReachedToday = true,
                            diminishedRewardApplied = false, dayKeyUtc = "2026-12-17", playedAt = 1_770_000_000_000L,
                            isVerified = true, recordType = "VERIFIED_ACHIEVEMENT")
                    }, totalXp = 600, totalCoins = 0, todayGameXp = 600, syncedAt = 1_770_000_005_000L))
            }
        }
        val manager = OfflineSyncManager(apiService = api, courseDao = NoopCourseDao(), syncDao = syncDao,
            syncMutex = Mutex(), sessionStore = sessionStore, securityManager = securityManager,
            allowedGames = setOf("MATH_SPEED", "MEMORY_MATRIX"))
        val repo = GameProgressRepository(db.gameRecordDao(), manager, api)
        manager.setGameSyncReconciler { owner, response ->
            db.withTransaction { repo.reconcileServerSyncBatch(owner, response) }
        }
        val math = GameRoundSubmission(sessionId = "mixed_math_01", gameType = GameType.MATH_SPEED,
            difficulty = GameDifficulty.EASY, ageGroup = AgeGroup.KIDS, correctCount = 1, totalCount = 1,
            mistakesCount = 0, durationSeconds = 5, comboPeak = 1)
        val memory = math.copy(sessionId = "mixed_memory_01", gameType = GameType.MEMORY_MATRIX)
        repo.submitCompletedRound("user_a", true, math)
        repo.submitCompletedRound("user_a", true, memory)
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(2, syncDao.items.size)
        assertEquals(2, db.gameRecordDao().getPendingInsertRecords("user_a").size)
        wrongType = false
        // The server reply now matches the queue. Simulate a restored local row
        // with the same owner and session but a different game in the second slot.
        val dao = db.gameRecordDao()
        val first = checkNotNull(dao.getRecord(math.sessionId, "user_a"))
        val second = checkNotNull(dao.getRecord(memory.sessionId, "user_a"))
        val collision = first.copy(sessionId = memory.sessionId)
        dao.upsertRecord(collision)
        val duplicate = runCatching { repo.submitCompletedRound("user_a", true, memory) }
        assertTrue(duplicate.exceptionOrNull() is IllegalStateException)
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(2, syncDao.items.size)
        assertEquals(first, dao.getRecord(math.sessionId, "user_a"))
        assertEquals(collision, dao.getRecord(memory.sessionId, "user_a"))
        dao.upsertRecord(second)
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Success)
        assertTrue(syncDao.items.isEmpty())
        assertTrue(db.gameRecordDao().getPendingInsertRecords("user_a").isEmpty())
        for (round in listOf(math, memory)) {
            val row = requireNotNull(db.gameRecordDao().getRecord(round.sessionId, "user_a"))
            assertEquals(GameSyncStatus.SYNCED.code, row.syncStatus)
            assertTrue(row.mathSyncPayload == null && row.pendingPayloadJson == null)
        }
    }

    @Test
    fun `unified upgrade keeps unsent math answers and existing drafts from versions four five and six`() {
        val sql = db.openHelper.writableDatabase
        for (version in 4..6) {
            sql.execSQL("DROP TABLE IF EXISTS math_round_drafts")
            sql.execSQL("DROP TABLE game_records")
            RtiqaDatabase.MIGRATION_1_2.migrate(sql)
            RtiqaDatabase.MIGRATION_2_3.migrate(sql)
            RtiqaDatabase.MIGRATION_3_4.migrate(sql)
            sql.execSQL("""
                INSERT INTO game_records VALUES ('math001','a','MATH_SPEED','EASY','KIDS',
                    800,1000,4,4,100,41,5,22,2,1,'2026-12-18','QUEUED_FOR_SYNC',0,'VERIFIED_ACHIEVEMENT','answers')
            """.trimIndent())
            if (version >= 5) {
                RtiqaDatabase.MIGRATION_4_5.migrate(sql)
                sql.execSQL("INSERT INTO math_round_drafts VALUES ('a','EASY','KIDS','draft',3,'checkpoint')")
            }
            if (version == 6) RtiqaDatabase.MIGRATION_5_6.migrate(sql)
            when (version) {
                4 -> RtiqaDatabase.MIGRATION_4_7
                5 -> RtiqaDatabase.MIGRATION_5_7
                else -> RtiqaDatabase.MIGRATION_6_7
            }.migrate(sql)
            sql.query("SELECT mathSyncPayload, pendingPayloadJson FROM game_records").use {
                assertTrue(it.moveToFirst())
                assertEquals("answers", it.getString(0))
                assertTrue(it.isNull(1))
            }
            sql.query("SELECT payloadJson FROM math_round_drafts").use {
                assertEquals(version >= 5, it.moveToFirst())
                if (version >= 5) assertEquals("checkpoint", it.getString(0))
            }
        }
    }

    @Test
    fun `memory version five keeps exact mistakes per owner`() {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("DROP TABLE game_records")
        sql.execSQL("DROP TABLE math_round_drafts")
        sql.execSQL("""
            CREATE TABLE game_records (
                sessionId TEXT NOT NULL, ownerUserId TEXT NOT NULL, gameType TEXT NOT NULL,
                difficulty TEXT NOT NULL, ageGroup TEXT NOT NULL, score INTEGER NOT NULL,
                maxScore INTEGER NOT NULL, correctCount INTEGER NOT NULL, totalCount INTEGER NOT NULL,
                accuracyPercent INTEGER NOT NULL, xpEarned INTEGER NOT NULL, coinsEarned INTEGER NOT NULL,
                durationSeconds INTEGER NOT NULL, comboPeak INTEGER NOT NULL, playedAt INTEGER NOT NULL,
                dayKeyUtc TEXT NOT NULL, syncStatus TEXT NOT NULL, isVerified INTEGER NOT NULL,
                recordType TEXT NOT NULL, pendingPayloadJson TEXT, mistakesCount INTEGER,
                PRIMARY KEY(ownerUserId, sessionId))
        """.trimIndent())
        sql.execSQL("""
            INSERT INTO game_records VALUES
            ('round001','a','MEMORY_MATRIX','EASY','KIDS',861,1000,4,4,57,41,5,22,2,1,
                '2026-12-18','QUEUED_FOR_SYNC',0,'VERIFIED_ACHIEVEMENT','original',3),
            ('round001','b','MEMORY_MATRIX','EASY','KIDS',0,1000,0,4,0,0,0,7,0,2,
                '2026-12-18','SYNCED',0,'TRAINING',NULL,5)
        """.trimIndent())
        RtiqaDatabase.MIGRATION_5_7.migrate(sql)
        sql.query("SELECT pendingPayloadJson, mistakesCount FROM game_records ORDER BY ownerUserId").use {
            assertTrue(it.moveToFirst())
            assertEquals("original", it.getString(0))
            assertEquals(3, it.getInt(1))
            assertTrue(it.moveToNext())
            assertEquals(5, it.getInt(1))
        }
    }

    private class InMemorySyncDao : SyncDao {
        val items = mutableListOf<SyncQueueEntity>()
        var failNextInsert = false
        override fun getAllPendingSyncItems(userId: String, sessionId: String): Flow<List<SyncQueueEntity>> =
            flowOf(items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId })
        override suspend fun getPendingSyncItemsList(userId: String, sessionId: String): List<SyncQueueEntity> =
            items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId }
        override suspend fun insertSyncItem(item: SyncQueueEntity) {
            if (failNextInsert) { failNextInsert = false; throw IOException("Simulated enqueue failure") }
            items.removeAll { it.id == item.id }
            items.add(item)
        }
        override suspend fun deleteSyncItem(id: String) { items.removeAll { it.id == id } }
        override suspend fun clearAll() { items.clear() }
    }

    private class MutableSessionStore(
        private var uid: String,
        private var sid: String,
        private var jwt: String
    ) : RestSessionStore {
        fun switch(userId: String, sessionId: String, token: String) {
            uid = userId; sid = sessionId; jwt = token
        }
        override fun saveSession(token: String, organizationId: String?) { jwt = token }
        override fun getSessionToken(): String = jwt
        override fun getActiveOrganizationId(): String? = null
        override fun updateActiveOrganizationId(organizationId: String?) {}
        override fun generateAndSaveSessionId(): String = sid
        override fun getSessionId(): String = sid
        override fun clearSession() {}
    }

    private class MutableSecurityManager(var userId: String) : SecurityManager {
        override fun putEncryptedString(key: String, value: String) {}
        override fun getEncryptedString(key: String, defaultValue: String?): String? =
            if (key == "user_id") userId else defaultValue
        override fun removeKey(key: String) {}
        override fun clearAll() {}
    }

    private class NoopCourseDao : CourseDao {
        override fun getAllCourses(): Flow<List<CourseEntity>> = flowOf(emptyList())
        override fun getCoursesForSchool(schoolId: String): Flow<List<CourseEntity>> = flowOf(emptyList())
        override suspend fun getAllCoursesList(): List<CourseEntity> = emptyList()
        override fun getCourseById(id: String): Flow<CourseEntity?> = flowOf(null)
        override suspend fun insertCourse(course: CourseEntity) {}
        override suspend fun insertCourses(courses: List<CourseEntity>) {}
        override suspend fun deleteCourseById(id: String) {}
        override suspend fun updateEnrollmentStatus(id: String, isEnrolled: Boolean) {}
        override suspend fun updateBookmarkStatus(id: String, isBookmarked: Boolean) {}
        override suspend fun updateDownloadStatus(id: String, isDownloaded: Boolean) {}
        override suspend fun updateCourseProgress(id: String, progressPercent: Float) {}
    }

    private open class StubRtiqaApiService : RtiqaApiService {
        override suspend fun login(request: LoginRequestDto): Response<AuthResponseDto> = error("unused")
        override suspend fun register(request: RegisterRequestDto): Response<AuthResponseDto> = error("unused")
        override suspend fun getUserProfile(): Response<NetworkUserDto> = error("unused")
        override suspend fun getCourses(
            category: String?,
            programType: String?,
            countryCode: String?,
            educationSystem: String?,
            stage: String?,
            gradeLevel: String?,
            semester: String?,
            ageGroup: String?,
            discipline: String?,
            language: String?,
            bookmarkedOnly: Boolean?,
            search: String?
        ): Response<List<NetworkCourseDto>> = Response.success(emptyList())
        override suspend fun getCurriculumFrameworks(programType: String?, countryCode: String?) =
            Response.success(emptyList<NetworkCurriculumFrameworkDto>())
        override suspend fun enrollInCourse(courseId: String): Response<NetworkEnrollResponseDto> = error("unused")
        override suspend fun getCourseUnits(courseId: String) = Response.success(emptyList<NetworkCourseUnitDto>())
        override suspend fun createCourse(request: NetworkCreateCourseRequestDto): Response<NetworkCourseDto> = error("unused")
        override suspend fun createCourseUnit(courseId: String, request: NetworkCreateUnitRequestDto): Response<NetworkCourseUnitDto> = error("unused")
        override suspend fun createLesson(courseId: String, request: NetworkCreateLessonRequestDto): Response<NetworkLessonDto> = error("unused")
        override suspend fun getCourse(courseId: String): Response<NetworkCourseDto> = error("unused")
        override suspend fun getCourseLessons(courseId: String): Response<List<NetworkLessonDto>> = Response.success(emptyList())
        override suspend fun getLesson(courseId: String, lessonId: String): Response<NetworkLessonDto> = error("unused")
        override suspend fun completeLesson(courseId: String, lessonId: String): Response<LessonCompletionResponseDto> = error("unused")
        override suspend fun updateLessonProgress(courseId: String, lessonId: String, request: LessonProgressRequestDto): Response<LessonProgressResponseDto> = error("unused")
        override suspend fun syncOfflineData(payload: NetworkSyncPayloadDto): Response<NetworkSyncResponseDto> = error("unused")
        override suspend fun updateChildSafety(dto: NetworkChildSafetyDto): Response<NetworkChildSafetyDto> = error("unused")
        override suspend fun exportUserData(): Response<NetworkUserDataExportDto> = error("unused")
        override suspend fun deleteUserAccount(): Response<NetworkDeleteAccountResponseDto> = error("unused")
        override suspend fun dailyTutor(): Response<Map<String, com.rtiqa.core.network.api.NetworkAiGenerateResponse>> = error("Unexpected daily tutor request")
        override suspend fun tutorAvailability(owner: com.rtiqa.core.network.api.TutorSession): Response<com.rtiqa.core.network.api.TutorAvailability> = error("Unexpected tutor request")
        override suspend fun generateAiGuidance(request: NetworkAiGenerateRequest, owner: com.rtiqa.core.network.api.TutorSession): Response<NetworkAiGenerateResponse> = error("unused")
        override suspend fun getClassGradebook(classId: String): Response<ClassGradebookDto> = error("unused")
        override suspend fun getAcademicClasses(): Response<List<AcademicClassDto>> = error("unused")
        override suspend fun getTournaments(scope: String?, category: String?, status: String?): Response<List<NetworkTournamentDto>> = error("unused")
        override suspend fun getTournament(tournamentId: String): Response<NetworkTournamentDto> = error("unused")
        override suspend fun getTournamentQuestions(tournamentId: String): Response<List<NetworkTournamentQuestionDto>> = error("unused")
        override suspend fun registerForTournament(tournamentId: String): Response<NetworkTournamentRegisterResponseDto> = error("unused")
        override suspend fun submitTournamentAnswers(tournamentId: String, request: NetworkTournamentSubmitRequestDto): Response<NetworkTournamentSubmitResponseDto> = error("unused")
        override suspend fun getTournamentLeaderboard(tournamentId: String): Response<NetworkTournamentLeaderboardDto> = error("unused")
        override suspend fun getTournamentCertificate(tournamentId: String): Response<NetworkTournamentCertificateDto> = error("unused")
        override suspend fun getTournamentStages(tournamentId: String): Response<List<NetworkTournamentStageDto>> = error("unused")
        override suspend fun registerTeam(tournamentId: String, request: NetworkTeamRegistrationRequestDto): Response<NetworkTeamRegistrationResponseDto> = error("unused")
        override suspend fun getLearningPaths(discipline: String?): Response<List<NetworkLearningPathDto>> = error("unused")
        override suspend fun getSmartRecommendations(): Response<List<NetworkLearningRecommendationDto>> = error("unused")
        override suspend fun getUserSkillsMastery(): Response<List<NetworkSkillMasteryDto>> = error("unused")
        override suspend fun toggleCourseBookmark(courseId: String): Response<NetworkBookmarkActionResponseDto> = error("unused")
        override suspend fun saveLearningResume(courseId: String, request: NetworkSaveResumeRequestDto): Response<Map<String, Boolean>> = error("unused")
        override suspend fun getLearningResume(courseId: String): Response<NetworkLearningResumeDto> = error("unused")
        override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<NetworkGameSyncBatchResponseDto> = error("unused")
        override suspend fun getGameRecords(session: com.rtiqa.core.network.api.GameSyncSession, limit: Int): Response<NetworkGameHistoryResponseDto> = error("unused")
    }
}
