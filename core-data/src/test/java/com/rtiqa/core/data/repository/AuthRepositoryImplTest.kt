package com.rtiqa.core.data.repository

import androidx.test.core.app.ApplicationProvider
import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.UserProfileEntity
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.api.AcademicClassDto
import com.rtiqa.core.network.api.AuthResponseDto
import com.rtiqa.core.network.api.ClassGradebookDto
import com.rtiqa.core.network.api.LessonCompletionResponseDto
import com.rtiqa.core.network.api.LoginRequestDto
import com.rtiqa.core.network.api.NetworkCourseDto
import com.rtiqa.core.network.api.NetworkLessonDto
import com.rtiqa.core.network.api.NetworkSyncPayloadDto
import com.rtiqa.core.network.api.NetworkSyncResponseDto
import com.rtiqa.core.network.api.NetworkUserDto
import com.rtiqa.core.network.api.RegisterRequestDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class AuthRepositoryImplTest {

    private companion object {
        const val sid = "11111111-1111-4111-8111-111111111111"
        fun token(id: String = "u1", lifetime: Long = 3600, googleDigest: String? = null): String {
            val expiry = System.currentTimeMillis() / 1000 + lifetime
            val claims = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("""{"exp":$expiry,"session_id":"$sid","sub":"$id"""" +
                    (googleDigest?.let { ""","rtiqa_google_session":"$it"""" } ?: "") + "}").toByteArray())
            return "header.$claims.signature"
        }
    }

    private class Identity : com.rtiqa.core.network.api.IdentityApi {
        override suspend fun resetPassword(data: Map<String, String>) = Response.success(Unit)
        override suspend fun completeRecovery(data: Map<String, String>) = Response.success(204, Unit)
        override suspend fun logout() = Response.success(Unit)
        var refreshes = 0
        var userId = "u1"
        var offline = false
        var name = "Alex"
        var revoked = false
        override suspend fun me() = Response.success(mapOf("user_id" to userId))
        override suspend fun confirm(data: Map<String, String>) = Response.success(204, Unit)
        override suspend fun resend(data: Map<String, String>) = Response.success(Unit)
        override suspend fun updateName(data: Map<String, String>): Response<Unit> {
            name = data.getValue("name")
            return Response.success(Unit)
        }
        override suspend fun logoutEverywhere(): Response<Unit> {
            revoked = true
            return Response.success(Unit)
        }
        override suspend fun refresh(data: Map<String, String>): Response<AuthResponseDto> {
            if (offline) throw java.io.IOException()
            refreshes++
            val user = NetworkUserDto(userId, "alex@rtiqa.com", name, 5, 200)
            return Response.success(AuthResponseDto(token(userId), user, refresh_token = "rotated"))
        }
    }

    private class DynamicFakeApiService : RtiqaApiService {
        var shouldFailLogin = false
        var shouldFailRegister = false
        var isNetworkDown = false
        var errorStatusCode = 401

        override suspend fun login(request: LoginRequestDto): Response<AuthResponseDto> {
            if (isNetworkDown) throw java.io.IOException("Network down")
            if (shouldFailLogin) {
                return Response.error(errorStatusCode, ResponseBody.create(null, "Error"))
            }
            val user = NetworkUserDto("u1", request.email, "Alex", 5, 200)
            return Response.success(AuthResponseDto(token(), user, refresh_token = "refresh"))
        }

        override suspend fun register(request: RegisterRequestDto): Response<AuthResponseDto> {
            if (isNetworkDown) throw java.io.IOException("Network down")
            if (shouldFailRegister) {
                return Response.error(409, ResponseBody.create(null, "Conflict"))
            }
            return Response.success(202, AuthResponseDto(confirmationRequired = true))
        }

        override suspend fun getUserProfile(): Response<NetworkUserDto> {
            return Response.success(NetworkUserDto("u1", "alex@rtiqa.com", "Alex", 5, 200))
        }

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
        ): Response<List<NetworkCourseDto>> {
            return Response.success(emptyList())
        }

        override suspend fun getCurriculumFrameworks(
            programType: String?,
            countryCode: String?
        ): Response<List<com.rtiqa.core.network.api.NetworkCurriculumFrameworkDto>> {
            return Response.success(emptyList())
        }

        override suspend fun createCourse(
            request: com.rtiqa.core.network.api.NetworkCreateCourseRequestDto
        ): Response<NetworkCourseDto> {
            throw NotImplementedError()
        }

        override suspend fun getCourse(courseId: String): Response<NetworkCourseDto> {
            throw NotImplementedError()
        }

        override suspend fun enrollInCourse(
            courseId: String
        ): Response<com.rtiqa.core.network.api.NetworkEnrollResponseDto> {
            throw NotImplementedError()
        }

        override suspend fun getCourseUnits(
            courseId: String
        ): Response<List<com.rtiqa.core.network.api.NetworkCourseUnitDto>> {
            return Response.success(emptyList())
        }

        override suspend fun createCourseUnit(
            courseId: String,
            request: com.rtiqa.core.network.api.NetworkCreateUnitRequestDto
        ): Response<com.rtiqa.core.network.api.NetworkCourseUnitDto> {
            throw NotImplementedError()
        }

        override suspend fun getCourseLessons(courseId: String): Response<List<NetworkLessonDto>> {
            return Response.success(emptyList())
        }

        override suspend fun createLesson(
            courseId: String,
            request: com.rtiqa.core.network.api.NetworkCreateLessonRequestDto
        ): Response<NetworkLessonDto> {
            throw NotImplementedError()
        }

        override suspend fun getLesson(courseId: String, lessonId: String): Response<NetworkLessonDto> {
            throw NotImplementedError()
        }

        override suspend fun syncOfflineData(payload: NetworkSyncPayloadDto): Response<NetworkSyncResponseDto> {
            return Response.success(NetworkSyncResponseDto(true, System.currentTimeMillis(), "Synced"))
        }

        override suspend fun completeLesson(courseId: String, lessonId: String): Response<LessonCompletionResponseDto> {
            return Response.success(
                LessonCompletionResponseDto(
                    success = true,
                    lessonId = lessonId,
                    courseId = courseId,
                    completed = true,
                    courseProgressPercent = 100.0f,
                    completedLessons = 1,
                    totalLessons = 1
                )
            )
        }

        override suspend fun updateLessonProgress(
            courseId: String,
            lessonId: String,
            request: com.rtiqa.core.network.api.LessonProgressRequestDto
        ): Response<com.rtiqa.core.network.api.LessonProgressResponseDto> {
            return Response.success(
                LessonCompletionResponseDto(
                    success = true,
                    lessonId = lessonId,
                    courseId = courseId,
                    completed = true,
                    courseProgressPercent = 100.0f,
                    completedLessons = 1,
                    totalLessons = 1
                )
            )
        }

        override suspend fun getClassGradebook(classId: String): Response<ClassGradebookDto> {
            throw NotImplementedError()
        }

        override suspend fun getAcademicClasses(): Response<List<AcademicClassDto>> {
            throw NotImplementedError()
        }
        override suspend fun updateChildSafety(dto: com.rtiqa.core.network.api.NetworkChildSafetyDto): Response<com.rtiqa.core.network.api.NetworkChildSafetyDto> =
            error("Unexpected API call: updateChildSafety")

        override suspend fun exportUserData(): Response<com.rtiqa.core.network.api.NetworkUserDataExportDto> =
            error("Unexpected API call: exportUserData")

        override suspend fun deleteUserAccount(): Response<com.rtiqa.core.network.api.NetworkDeleteAccountResponseDto> =
            error("Unexpected API call: deleteUserAccount")

        override suspend fun dailyTutor(): Response<Map<String, com.rtiqa.core.network.api.NetworkAiGenerateResponse>> = error("Unexpected daily tutor request")
        override suspend fun tutorAvailability(owner: com.rtiqa.core.network.api.TutorSession): Response<com.rtiqa.core.network.api.TutorAvailability> = error("Unexpected tutor request")
        override suspend fun generateAiGuidance(request: com.rtiqa.core.network.api.NetworkAiGenerateRequest, owner: com.rtiqa.core.network.api.TutorSession): Response<com.rtiqa.core.network.api.NetworkAiGenerateResponse> =
            error("Unexpected API call: generateAiGuidance")

        override suspend fun getTournaments(scope: String?, category: String?, status: String?): Response<List<com.rtiqa.core.network.api.NetworkTournamentDto>> =
            error("Unexpected API call: getTournaments")

        override suspend fun getTournament(tournamentId: String): Response<com.rtiqa.core.network.api.NetworkTournamentDto> =
            error("Unexpected API call: getTournament")

        override suspend fun getTournamentQuestions(tournamentId: String): Response<List<com.rtiqa.core.network.api.NetworkTournamentQuestionDto>> =
            error("Unexpected API call: getTournamentQuestions")

        override suspend fun registerForTournament(tournamentId: String): Response<com.rtiqa.core.network.api.NetworkTournamentRegisterResponseDto> =
            error("Unexpected API call: registerForTournament")

        override suspend fun submitTournamentAnswers(tournamentId: String, request: com.rtiqa.core.network.api.NetworkTournamentSubmitRequestDto): Response<com.rtiqa.core.network.api.NetworkTournamentSubmitResponseDto> =
            error("Unexpected API call: submitTournamentAnswers")

        override suspend fun getTournamentLeaderboard(tournamentId: String): Response<com.rtiqa.core.network.api.NetworkTournamentLeaderboardDto> =
            error("Unexpected API call: getTournamentLeaderboard")

        override suspend fun getTournamentCertificate(tournamentId: String): Response<com.rtiqa.core.network.api.NetworkTournamentCertificateDto> =
            error("Unexpected API call: getTournamentCertificate")

        override suspend fun getTournamentStages(tournamentId: String): Response<List<com.rtiqa.core.network.api.NetworkTournamentStageDto>> =
            Response.success(emptyList())

        override suspend fun registerTeam(tournamentId: String, request: com.rtiqa.core.network.api.NetworkTeamRegistrationRequestDto): Response<com.rtiqa.core.network.api.NetworkTeamRegistrationResponseDto> =
            Response.success(com.rtiqa.core.network.api.NetworkTeamRegistrationResponseDto(true, "team-1", request.teamName, "Registered"))

        override suspend fun getLearningPaths(discipline: String?): Response<List<com.rtiqa.core.network.api.NetworkLearningPathDto>> =
            Response.success(emptyList())

        override suspend fun getSmartRecommendations(): Response<List<com.rtiqa.core.network.api.NetworkLearningRecommendationDto>> =
            Response.success(emptyList())

        override suspend fun getUserSkillsMastery(): Response<List<com.rtiqa.core.network.api.NetworkSkillMasteryDto>> =
            Response.success(emptyList())

        override suspend fun toggleCourseBookmark(courseId: String): Response<com.rtiqa.core.network.api.NetworkBookmarkActionResponseDto> =
            Response.success(com.rtiqa.core.network.api.NetworkBookmarkActionResponseDto(true, courseId, true, "Success"))

        override suspend fun saveLearningResume(courseId: String, request: com.rtiqa.core.network.api.NetworkSaveResumeRequestDto): Response<Map<String, Boolean>> =
            Response.success(mapOf("success" to true))

        override suspend fun getLearningResume(courseId: String): Response<com.rtiqa.core.network.api.NetworkLearningResumeDto> =
            Response.success(com.rtiqa.core.network.api.NetworkLearningResumeDto(courseId, "Course", "lesson-1", "Lesson 1", 0, 0f, 0L))

        override suspend fun syncGameRecords(request: com.rtiqa.core.network.api.NetworkGameSyncBatchRequestDto, session: com.rtiqa.core.network.api.GameSyncSession): Response<com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto> =
            Response.success(
                com.rtiqa.core.network.api.NetworkGameSyncBatchResponseDto(
                    success = true,
                    results = emptyList(),
                    totalXp = 0,
                    totalCoins = 0,
                    todayGameXp = 0,
                    syncedAt = 0L
                )
            )

        override suspend fun getGameRecords(session: com.rtiqa.core.network.api.GameSyncSession, limit: Int): Response<com.rtiqa.core.network.api.NetworkGameHistoryResponseDto> =
            Response.success(
                com.rtiqa.core.network.api.NetworkGameHistoryResponseDto(
                    totalXp = 0,
                    totalCoins = 0,
                    todayGameXp = 0,
                    totalRounds = 0,
                    streakDays = 0,
                    statsByGame = emptyList(),
                    records = emptyList()
                )
            )
    }


    private class DynamicFakeUserProfileDao : UserProfileDao {
        val stateFlow = MutableStateFlow<UserProfileEntity?>(null)
        override fun getUserProfile(): Flow<UserProfileEntity?> = stateFlow
        override suspend fun insertOrUpdateProfile(profile: UserProfileEntity) {
            stateFlow.value = profile
        }
        override suspend fun clearUserProfile() {
            stateFlow.value = null
        }
    }

    private class FakeSecurityManager : SecurityManager {
        private val map = mutableMapOf<String, String>()
        override fun putEncryptedString(key: String, value: String) { map[key] = value }
        override fun getEncryptedString(key: String, defaultValue: String?) = map[key] ?: defaultValue
        override fun removeKey(key: String) { map.remove(key) }
        override fun clearAll() { map.clear() }
    }

    private class FakeDataStore(context: android.content.Context) : RtiqaPreferencesDataStore(context) {
        var activeUserId: String? = null
        override suspend fun setActiveUserId(userId: String?) {
            activeUserId = userId
        }
    }

    private fun createRepository(
        apiService: DynamicFakeApiService,
        userProfileDao: DynamicFakeUserProfileDao,
        securityManager: FakeSecurityManager,
        dataStore: FakeDataStore,
        identity: Identity = Identity(),
        google: com.rtiqa.core.network.api.GoogleIdentityApi? = null,
        clearGoogle: suspend () -> Unit = {}
    ) = AuthRepositoryImpl(
        database = object : com.rtiqa.core.database.RtiqaDatabase() { override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): androidx.sqlite.db.SupportSQLiteOpenHelper { throw NotImplementedError() } override fun createInvalidationTracker(): androidx.room.InvalidationTracker { throw NotImplementedError() } override fun clearAllTables() {} override fun userProfileDao(): com.rtiqa.core.database.dao.UserProfileDao { throw NotImplementedError() } override fun courseDao(): com.rtiqa.core.database.dao.CourseDao { throw NotImplementedError() } override fun lessonDao(): com.rtiqa.core.database.dao.LessonDao { throw NotImplementedError() } override fun aiInsightDao(): com.rtiqa.core.database.dao.AiInsightDao { throw NotImplementedError() } override fun syncDao(): com.rtiqa.core.database.dao.SyncDao { throw NotImplementedError() } override fun enterpriseDao(): com.rtiqa.core.database.dao.EnterpriseDao { throw NotImplementedError() } override fun schoolClassDao(): com.rtiqa.core.database.dao.SchoolClassDao { throw NotImplementedError() } override fun academicDao(): com.rtiqa.core.database.dao.AcademicDao { throw NotImplementedError() } override fun schoolManagementCoreDao(): com.rtiqa.core.database.dao.SchoolManagementCoreDao { throw NotImplementedError() } override fun clearSensitiveData() { } },
        apiService = apiService,
        userProfileDao = userProfileDao,
        preferencesDataStore = dataStore,
        securityManager = securityManager,
        sessionStore = com.rtiqa.core.network.session.RestSessionStoreImpl(securityManager),
        syncMutex = kotlinx.coroutines.sync.Mutex(),
        identity = identity,
        google = google,
        clearGoogleCredentialState = clearGoogle
    )

    private class FakeGoogleApi : com.rtiqa.core.network.api.GoogleIdentityApi {
        private val raw = "ab".repeat(32)
        var wrongMarker = false
        var requests = 0
        override suspend fun availability() = Response.success(com.rtiqa.core.network.api.GoogleAvailabilityDto(true))
        override suspend fun challenge() = Response.success(com.rtiqa.core.network.api.GoogleChallengeDto(
            raw, System.currentTimeMillis()/1000+300, "1234-web.apps.googleusercontent.com"))
        override suspend fun login(request: com.rtiqa.core.network.api.GoogleLoginRequestDto): Response<AuthResponseDto> {
            requests++
            assertEquals(raw,request.nonce)
            val marker = java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            return Response.success(AuthResponseDto(token("google-user",googleDigest = if(wrongMarker) "cd".repeat(32) else marker),
                NetworkUserDto("google-user","learner@gmail.com","Learner",1,0), refresh_token="google-refresh"))
        }
    }

    @Test fun googleUsesExistingEncryptedStoreAndClearsOldProfileAndPickerOnLogout() = runTest {
        val sec = FakeSecurityManager()
        val dao = DynamicFakeUserProfileDao()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val google = FakeGoogleApi()
        var cleared = false
        val repo = createRepository(DynamicFakeApiService(),dao,sec,ds,google=google,clearGoogle={ cleared=true })
        repo.login("alex@rtiqa.com","password123")
        val challenge = checkNotNull(repo.googleChallenge().getOrNull())
        assertTrue(repo.loginWithGoogle("a".repeat(128),challenge) is RtiqaResult.Success)
        assertEquals("google-user",repo.getCurrentUserId())
        assertEquals("google-user",ds.activeUserId)
        assertEquals("google-user",dao.getUserProfile().first()?.id)
        assertEquals("google-refresh",sec.getEncryptedString("rtiqa_refresh_token"))
        assertTrue(repo.logout() is RtiqaResult.Success)
        assertNull(ds.activeUserId)
        assertNull(dao.getUserProfile().first())
        assertTrue(cleared)
    }

    @Test fun wrongMarkerOrStalePickerCannotReplaceExistingAccount() = runTest {
        val sec = FakeSecurityManager()
        val dao = DynamicFakeUserProfileDao()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val google = FakeGoogleApi().apply { wrongMarker=true }
        val repo = createRepository(DynamicFakeApiService(),dao,sec,ds,google=google)
        repo.login("alex@rtiqa.com","password123")
        val challenge = checkNotNull(repo.googleChallenge().getOrNull())
        assertTrue(repo.loginWithGoogle("a".repeat(128),challenge) is RtiqaResult.Error)
        assertEquals("u1",repo.getCurrentUserId())
        repo.logout()
        assertTrue(repo.loginWithGoogle("a".repeat(128),challenge) is RtiqaResult.Error)
        assertEquals(1,google.requests)
        assertNull(repo.getCurrentUserId())
    }

    @Test fun concurrentRotationConsumesOneGrantAndKeepsItsOwner() = runTest {
        val identity = Identity()
        val sec = FakeSecurityManager()
        val repo = createRepository(DynamicFakeApiService(), DynamicFakeUserProfileDao(), sec,
            FakeDataStore(ApplicationProvider.getApplicationContext()), identity)
        repo.login("alex@rtiqa.com", "password123")
        sec.putEncryptedString("rtiqa_rest_auth_token", token(lifetime = -10))
        assertNull(repo.observeUserSession().first())
        kotlinx.coroutines.coroutineScope {
            val tasks = List(5) { async { repo.maintainSession() } }
            tasks.forEach { assertTrue(it.await()) }
        }
        assertEquals(1, identity.refreshes)
        assertEquals("rotated", sec.getEncryptedString("rtiqa_refresh_token"))
        assertEquals("u1", repo.observeUserSession().first()?.id)
    }

    @Test fun expiredOfflineSessionStaysLockedUntilRefresh() = runTest {
        val identity = Identity()
        val sec = FakeSecurityManager()
        val repo = createRepository(DynamicFakeApiService(), DynamicFakeUserProfileDao(), sec,
            FakeDataStore(ApplicationProvider.getApplicationContext()), identity)
        repo.login("alex@rtiqa.com", "password123")
        sec.putEncryptedString("rtiqa_rest_auth_token", token(lifetime = -10))
        identity.offline = true
        assertEquals(false, repo.maintainSession())
        assertNull(repo.getCurrentUserId())
        assertNull(repo.observeUserSession().first())
        identity.offline = false
        assertTrue(repo.maintainSession())
        assertEquals("u1", repo.getCurrentUserId())
    }

    @Test fun refreshForAnotherUserCannotReplaceThisAccount() = runTest {
        val identity = Identity()
        val sec = FakeSecurityManager()
        val dao = DynamicFakeUserProfileDao()
        val repo = createRepository(DynamicFakeApiService(), dao, sec,
            FakeDataStore(ApplicationProvider.getApplicationContext()), identity)
        repo.login("alex@rtiqa.com", "password123")
        sec.putEncryptedString("rtiqa_rest_auth_token", token(lifetime = 5))
        identity.userId = "u2"
        assertEquals(false, repo.maintainSession())
        assertNull(repo.getCurrentUserId())
        assertNull(dao.stateFlow.value)
        assertNull(sec.getEncryptedString("rtiqa_refresh_token"))
    }

    @Test fun changedSubjectOrRejectedSessionClearsAllAccess() = runTest {
        val identity = Identity()
        val sec = FakeSecurityManager()
        val repo = createRepository(DynamicFakeApiService(), DynamicFakeUserProfileDao(), sec,
            FakeDataStore(ApplicationProvider.getApplicationContext()), identity)
        repo.login("alex@rtiqa.com", "password123")
        sec.putEncryptedString("user_id", "u2")
        assertNull(repo.getCurrentUserId())
        assertEquals(false, repo.maintainSession(validate = true))
        assertEquals(0, identity.refreshes)
        repo.login("alex@rtiqa.com", "password123")
        identity.userId = "other"
        assertEquals(false, repo.maintainSession(validate = true))
        assertNull(sec.getEncryptedString("rtiqa_rest_auth_token"))
        assertNull(sec.getEncryptedString("rtiqa_refresh_token"))
    }

    @Test fun profileRequiresSameSessionAndGlobalLogoutClearsLocalState() = runTest {
        val identity = Identity()
        val sec = FakeSecurityManager()
        val repo = createRepository(DynamicFakeApiService(), DynamicFakeUserProfileDao(), sec,
            FakeDataStore(ApplicationProvider.getApplicationContext()), identity)
        repo.login("alex@rtiqa.com", "password123")
        assertTrue(repo.rename("wrong", "Other") is RtiqaResult.Error)
        assertEquals("Alex", identity.name)
        assertTrue(repo.rename(sid, "الاسم الجديد") is RtiqaResult.Success)
        assertEquals("الاسم الجديد", repo.observeUserSession().first()?.name)
        assertTrue(repo.endSession(true) is RtiqaResult.Success)
        assertTrue(identity.revoked)
        assertNull(repo.observeUserSession().first())
        assertNull(sec.getEncryptedString("rtiqa_refresh_token"))
    }

    // Test 1: Correct login
    @Test
    fun login_correctCredentials_returnsSuccess() = runTest {
        val apiService = DynamicFakeApiService()
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        val result = repo.login("alex@rtiqa.com", "password123")
        assertTrue(result is RtiqaResult.Success)
        assertEquals(sid, sec.getEncryptedString("rtiqa_rest_session_id"))
        assertEquals("refresh", sec.getEncryptedString("rtiqa_refresh_token"))
        assertEquals("u1", ds.activeUserId)
    }

    // Test 2: Wrong password
    @Test
    fun login_wrongPassword_returnsAuthError() = runTest {
        val apiService = DynamicFakeApiService().apply {
            shouldFailLogin = true
            errorStatusCode = 401
        }
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        val result = repo.login("alex@rtiqa.com", "wrong_pass")
        assertTrue(result is RtiqaResult.Error)
        assertTrue((result as RtiqaResult.Error).error is RtiqaError.AuthError)
    }

    // Test 3: Non-existent user
    @Test
    fun login_nonExistentUser_returnsAuthError() = runTest {
        val apiService = DynamicFakeApiService().apply {
            shouldFailLogin = true
            errorStatusCode = 404
        }
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        val result = repo.login("nobody@rtiqa.com", "pass")
        assertTrue(result is RtiqaResult.Error)
    }

    // Test 4: Create new account
    @Test
    fun register_createNewAccount_returnsSuccess() = runTest {
        val apiService = DynamicFakeApiService()
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        val result = repo.register("Sara", "sara@rtiqa.com", "pass123")
        assertTrue(result is RtiqaResult.Success)
        assertNull(ds.activeUserId)
        assertNull(repo.observeUserSession().first())
        assertNull(sec.getEncryptedString("rtiqa_rest_auth_token"))
        assertNull(dao.stateFlow.value)
    }

    // Test 5: Registration rejected
    @Test
    fun register_apiFailure_doesNotCreateLocalProfile() = runTest {
        val apiService = DynamicFakeApiService().apply { shouldFailRegister = true }
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        val result = repo.register("Existing User", "exist@rtiqa.com", "pass")
        assertTrue(result is RtiqaResult.Error)
        assertNull(ds.activeUserId)
        assertNull(sec.getEncryptedString("rtiqa_rest_auth_token"))
    }

    // Test 6: Forgot password
    @Test
    fun resetPassword_alwaysReturnsSuccess() = runTest {
        val repo = createRepository(
            DynamicFakeApiService(),
            DynamicFakeUserProfileDao(),
            FakeSecurityManager(),
            FakeDataStore(ApplicationProvider.getApplicationContext())
        )

        val result = repo.resetPassword("alex@rtiqa.com")
        assertTrue(result is RtiqaResult.Success)
    }

    // Test 7: Logout
    @Test
    fun logout_clearsDataAndSession() = runTest {
        val dao = DynamicFakeUserProfileDao()
        val sec = FakeSecurityManager().apply { putEncryptedString("rtiqa_rest_auth_token", "token") }
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext()).apply { activeUserId = "u1" }
        val repo = createRepository(DynamicFakeApiService(), dao, sec, ds)

        val result = repo.logout()
        assertTrue(result is RtiqaResult.Success)
        assertNull(ds.activeUserId)
        assertNull(sec.getEncryptedString("rtiqa_rest_auth_token"))
        assertNull(dao.getUserProfile().first())
    }

    // Test 8: Re-open app & session persistence
    @Test
    fun observeUserSession_returnsPersistedUser() = runTest {
        val dao = DynamicFakeUserProfileDao().apply {
            insertOrUpdateProfile(UserProfileEntity("u1", "Alex", "alex@rtiqa.com", null, 100, 5))
        }
        val repo = createRepository(
            DynamicFakeApiService(),
            dao,
            FakeSecurityManager().apply {
                putEncryptedString("user_id", "u1")
                putEncryptedString("rtiqa_rest_session_id", sid)
                putEncryptedString("rtiqa_rest_auth_token", token())
            },
            FakeDataStore(ApplicationProvider.getApplicationContext())
        )

        val session = repo.observeUserSession().first()
        assertEquals("u1", session?.id)
        assertEquals("Alex", session?.name)
    }

    // Test 9: Protected screen attempt without login (no session)
    @Test
    fun observeUserSession_whenLoggedOut_returnsNull() = runTest {
        val dao = DynamicFakeUserProfileDao()
        val repo = createRepository(
            DynamicFakeApiService(),
            dao,
            FakeSecurityManager(),
            FakeDataStore(ApplicationProvider.getApplicationContext())
        )

        val session = repo.observeUserSession().first()
        assertNull(session)
    }

    // Test 10: Offline mode login with cached profile
    @Test
    fun login_offlineWithCachedProfile_rejectsLogin() = runTest {
        val apiService = DynamicFakeApiService().apply { isNetworkDown = true }
        val dao = DynamicFakeUserProfileDao().apply {
            insertOrUpdateProfile(UserProfileEntity("u1", "Alex", "alex@rtiqa.com", null, 100, 5))
        }
        val sec = FakeSecurityManager()
        val ds = FakeDataStore(ApplicationProvider.getApplicationContext())
        val repo = createRepository(apiService, dao, sec, ds)

        assertNull(repo.observeUserSession().first())
        val result = repo.login("alex@rtiqa.com", "anypass")
        assertTrue(result is RtiqaResult.Error)
        assertNull(ds.activeUserId)
        assertNull(sec.getEncryptedString("rtiqa_rest_auth_token"))
    }
}


// Dummy implementation of RtiqaDatabase for testing
abstract class FakeRtiqaDatabase : com.rtiqa.core.database.RtiqaDatabase() {
    // We don't need to implement anything since it's just passed along
}
// End of file
