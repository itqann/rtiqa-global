package com.rtiqa.core.data.sync

import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.network.api.NetworkGameSyncBatchRequestDto
import com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto
import com.rtiqa.core.network.api.NetworkGameSyncedSessionResultDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.api.NetworkSyncPayloadDto
import com.rtiqa.core.network.api.NetworkSyncResponseDto
import com.rtiqa.core.network.session.RestSessionStore
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.rtiqa.core.data.repository.FakeRtiqaApiService
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.logging.RtiqaLogger

class FakeIsolationSyncDao : SyncDao {
    val items = mutableListOf<SyncQueueEntity>()
    override fun getAllPendingSyncItems(userId: String, sessionId: String): Flow<List<SyncQueueEntity>> =
        flowOf(items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId })

    override suspend fun getPendingSyncItemsList(userId: String, sessionId: String): List<SyncQueueEntity> =
        items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId }

    override suspend fun insertSyncItem(item: SyncQueueEntity) {
        items.add(item)
    }

    override suspend fun deleteSyncItem(id: String) {
        items.removeAll { it.id == id }
    }

    override suspend fun clearAll() {
        items.clear()
    }
}

class OfflineSyncManagerIsolationTest {
    private lateinit var syncDao: FakeIsolationSyncDao
    private lateinit var managerA: OfflineSyncManager
    private lateinit var managerB: OfflineSyncManager

    @Before
    fun setUp() {
        RtiqaLog.initialize(object : RtiqaLogger {
            override fun d(tag: String, message: String) {}
            override fun i(tag: String, message: String) {}
            override fun w(tag: String, message: String, throwable: Throwable?) {}
            override fun e(tag: String, message: String, throwable: Throwable?) {}
        })

        syncDao = FakeIsolationSyncDao()

        val apiService = FakeRtiqaApiService()
        val courseDao = com.rtiqa.core.data.repository.FakeCourseDao()

        val sessionStoreA = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = null
            override fun getActiveOrganizationId() = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = "session_A"
            override fun getSessionId() = "session_A"
            override fun clearSession() {}
        }
        val securityManagerA = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? = if (key == "user_id") "user_A" else defaultValue
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }
        
        managerA = OfflineSyncManager(
            apiService = apiService,
            courseDao = courseDao,
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStoreA,
            securityManager = securityManagerA
        )

        val sessionStoreB = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = null
            override fun getActiveOrganizationId() = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = "session_B"
            override fun getSessionId() = "session_B"
            override fun clearSession() {}
        }
        val securityManagerB = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? = if (key == "user_id") "user_B" else defaultValue
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }
        
        managerB = OfflineSyncManager(
            apiService = apiService,
            courseDao = courseDao,
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStoreB,
            securityManager = securityManagerB
        )
    }

    @Test
    fun onlyAcknowledgedLessonsLeaveTheCurrentQueue() = runTest {
        val sizes = mutableListOf<Int>()
        val api = object : RtiqaApiService by FakeRtiqaApiService() {
            override suspend fun syncOfflineData(payload: NetworkSyncPayloadDto): retrofit2.Response<NetworkSyncResponseDto> {
                assertEquals("owner", payload.userId)
                sizes.add(payload.progressUpdates.size)
                for (item in payload.progressUpdates) {
                    assertEquals("LESSON_PROGRESS_UPDATE", item["type"])
                    assertEquals("org", QueuedLesson.adapter.fromJson(item.getValue("payload"))?.orgId)
                }
                return retrofit2.Response.success(NetworkSyncResponseDto(sizes.size != 2, 1L, "ack"))
            }
        }
        val session = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = "token"
            override fun getActiveOrganizationId() = "org"
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = "session"
            override fun getSessionId() = "session"
            override fun clearSession() {}
        }
        val security = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?) = "owner"
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }
        val manager = OfflineSyncManager(api, com.rtiqa.core.data.repository.FakeCourseDao(),
            syncDao, Mutex(), session, security)
        repeat(26) {
            val payload = QueuedLesson.adapter.toJson(QueuedLesson("lesson$it", "course", 0.5))
            assertTrue(manager.enqueueOfflineAction("LESSON_PROGRESS_UPDATE", payload) is RtiqaResult.Success)
        }
        val first = syncDao.items.first()
        syncDao.insertSyncItem(first.copy(id = "quiz", actionType = "SUBMIT_QUIZ_RESULT"))
        syncDao.insertSyncItem(first.copy(id = "other", payloadJson = QueuedLesson.adapter.toJson(QueuedLesson("lesson", "course", 0.5, "other"))))
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(3, syncDao.items.size)
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Success)
        assertEquals(listOf(25, 1, 1), sizes)
        assertEquals(setOf("quiz", "other"), syncDao.items.map { it.id }.toSet())
    }

    @Test
    fun `user B does not see user A items`() = runTest {
        managerA.enqueueOfflineAction("TEST_A", "{}")
        
        val allItems = syncDao.items
        assertEquals(1, allItems.size)
        assertEquals("user_A", allItems[0].ownerUserId)
        assertEquals("session_A", allItems[0].ownerSessionId)

        val pendingForB = syncDao.getPendingSyncItemsList("user_B", "session_B")
        assertTrue(pendingForB.isEmpty())
        
        val pendingForA = syncDao.getPendingSyncItemsList("user_A", "session_A")
        assertEquals(1, pendingForA.size)
    }

    @Test
    fun `missing userId does not create legacy_user and refuses enqueue with AuthError`() = runTest {
        val sessionStore = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = null
            override fun getActiveOrganizationId() = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = "session_valid"
            override fun getSessionId() = "session_valid"
            override fun clearSession() {}
        }
        val securityManagerWithoutUser = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? = null
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }

        val unauthenticatedManager = OfflineSyncManager(
            apiService = FakeRtiqaApiService(),
            courseDao = com.rtiqa.core.data.repository.FakeCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStore,
            securityManager = securityManagerWithoutUser
        )

        val result = unauthenticatedManager.enqueueOfflineAction("TEST_NO_USER", "{}")
        assertTrue(result is RtiqaResult.Error)
        val error = (result as RtiqaResult.Error).error
        assertTrue(error is RtiqaError.AuthError)
        assertEquals("No authenticated user ID", error.message)

        // Verify no sync items were inserted with legacy_user or fake ownership
        assertTrue(syncDao.items.isEmpty())
        assertTrue(syncDao.items.none { it.ownerUserId == "legacy_user" })
    }

    @Test
    fun `missing sessionId does not enqueue action and returns AuthError`() = runTest {
        val sessionStoreWithoutSession = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = null
            override fun getActiveOrganizationId() = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = ""
            override fun getSessionId() = null
            override fun clearSession() {}
        }
        val securityManagerWithUser = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? = if (key == "user_id") "valid_user_1" else defaultValue
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }

        val noSessionManager = OfflineSyncManager(
            apiService = FakeRtiqaApiService(),
            courseDao = com.rtiqa.core.data.repository.FakeCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionStoreWithoutSession,
            securityManager = securityManagerWithUser
        )

        val result = noSessionManager.enqueueOfflineAction("TEST_NO_SESSION", "{}")
        assertTrue(result is RtiqaResult.Error)
        val error = (result as RtiqaResult.Error).error
        assertTrue(error is RtiqaError.AuthError)
        assertEquals("No active session", error.message)

        assertTrue(syncDao.items.isEmpty())
    }

    @Test
    fun `observePendingSyncCount returns zero without fabricating legacy_user or legacy_session`() = runTest {
        val nullSessionStore = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = null
            override fun getActiveOrganizationId() = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = ""
            override fun getSessionId() = null
            override fun clearSession() {}
        }
        val nullSecurityManager = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? = null
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }

        val emptyManager = OfflineSyncManager(
            apiService = FakeRtiqaApiService(),
            courseDao = com.rtiqa.core.data.repository.FakeCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = nullSessionStore,
            securityManager = nullSecurityManager
        )

        val count = emptyManager.observePendingSyncCount().first()
        assertEquals(0, count)
        // Verify no queries were executed for "legacy_user" or "legacy_session"
        assertTrue(syncDao.items.none { it.ownerUserId == "legacy_user" || it.ownerSessionId == "legacy_session" })
    }

    @Test
    fun `game rounds sync globally without orgId, keep queue on network drop, and reconcile on retry`() = runTest {
        var shouldDropNetwork = true
        val sentBatches = mutableListOf<NetworkGameSyncBatchRequestDto>()
        val api = object : RtiqaApiService by FakeRtiqaApiService() {
            override suspend fun syncGameRecords(request: NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): retrofit2.Response<NetworkGameSyncBatchResponseDto> {
                if (shouldDropNetwork) throw java.io.IOException("Offline")
                sentBatches.add(request)
                return retrofit2.Response.success(
                    NetworkGameSyncBatchResponseDto(
                        success = true,
                        results = request.rounds.map { r ->
                            NetworkGameSyncedSessionResultDto(
                                sessionId = r.sessionId,
                                gameType = r.gameType,
                                difficulty = r.difficulty,
                                ageGroup = r.ageGroup,
                                newlyRecorded = true,
                                score = 777,
                                maxScore = 1000,
                                correctCount = r.correctCount,
                                totalCount = r.totalCount,
                                mistakesCount = r.mistakesCount,
                                durationSeconds = r.durationSeconds,
                                comboPeak = r.comboPeak,
                                accuracyPercent = 88,
                                xpEarned = 110,
                                coinsEarned = 8,
                                capReachedToday = false,
                                diminishedRewardApplied = false,
                                dayKeyUtc = "2026-12-17",
                                playedAt = r.playedAt ?: 1000L
                            )
                        },
                        totalXp = 510,
                        totalCoins = 28,
                        todayGameXp = 110,
                        syncedAt = 2000L
                    )
                )
            }
        }

        val sessionNoOrg = object : RestSessionStore {
            override fun saveSession(token: String, organizationId: String?) {}
            override fun getSessionToken() = "jwt_global_user"
            override fun getActiveOrganizationId(): String? = null
            override fun updateActiveOrganizationId(organizationId: String?) {}
            override fun generateAndSaveSessionId() = "sess_global_1"
            override fun getSessionId() = "sess_global_1"
            override fun clearSession() {}
        }
        val security = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?) = if (key == "user_id") "global_user_1" else defaultValue
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }

        var uploadTriggered = 0
        val reconciledOwners = mutableListOf<String>()
        val manager = OfflineSyncManager(
            apiService = api,
            courseDao = com.rtiqa.core.data.repository.FakeCourseDao(),
            syncDao = syncDao,
            syncMutex = Mutex(),
            sessionStore = sessionNoOrg,
            securityManager = security,
            scheduleUpload = { uploadTriggered++ }
        )
        manager.setGameSyncReconciler { owner, _ -> reconciledOwners.add(owner) }

        val gamePayload = """
            {"sessionId":"game-off-1","gameType":"MATH_SPEED","difficulty":"MEDIUM","ageGroup":"JUNIORS","correctCount":7,"totalCount":8,"mistakesCount":1,"durationSeconds":29,"comboPeak":5,"playedAt":1000}
        """.trimIndent()
        assertTrue(manager.enqueueOfflineAction("GAME_SESSION_RECORD", gamePayload) is RtiqaResult.Success)
        assertEquals(1, uploadTriggered)
        assertEquals(1, syncDao.items.size)

        // Attempt 1 while disconnected: must retain item in queue and NOT call reconciler
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Error)
        assertEquals(1, syncDao.items.size)
        assertTrue(reconciledOwners.isEmpty())

        // Reconnect: attempt 2 succeeds, drains queue, and triggers reconciler
        shouldDropNetwork = false
        assertTrue(manager.syncPendingItemsNow() is RtiqaResult.Success)
        assertEquals(1, sentBatches.size)
        assertEquals("game-off-1", sentBatches[0].rounds[0].sessionId)
        assertTrue(syncDao.items.isEmpty())
        assertEquals(listOf("global_user_1"), reconciledOwners)
    }
}
