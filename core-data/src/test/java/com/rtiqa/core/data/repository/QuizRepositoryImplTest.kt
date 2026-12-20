package com.rtiqa.core.data.repository

import com.rtiqa.core.database.dao.AcademicDao
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.entity.AcademicLessonEntity
import com.rtiqa.core.database.entity.AchievementBadgeEntity
import com.rtiqa.core.database.entity.AssessmentAttemptEntity
import com.rtiqa.core.database.entity.AssessmentEntity
import com.rtiqa.core.database.entity.AssignmentEntity
import com.rtiqa.core.database.entity.AssignmentSubmissionEntity
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.CurriculumModuleEntity
import com.rtiqa.core.database.entity.GradebookRecordEntity
import com.rtiqa.core.database.entity.LearningPathEntity
import com.rtiqa.core.database.entity.OfflineContentDownloadEntity
import com.rtiqa.core.database.entity.PrerequisiteEntity
import com.rtiqa.core.database.entity.QuestionBankEntity
import com.rtiqa.core.database.entity.SmartRecommendationEntity
import com.rtiqa.core.database.entity.StudentProgressEntity
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.data.sync.OfflineSyncManager
import com.rtiqa.core.domain.model.Question
import com.rtiqa.core.domain.model.QuestionType
import com.rtiqa.core.domain.model.Quiz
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
import com.rtiqa.core.network.session.RestSessionStore
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

class FakeAcademicDao : AcademicDao {
    val assessments = mutableListOf<AssessmentEntity>()
    val questions = mutableListOf<QuestionBankEntity>()
    val attempts = mutableListOf<AssessmentAttemptEntity>()

    override fun getModulesForCourse(courseId: String): Flow<List<CurriculumModuleEntity>> = flowOf(emptyList())
    override suspend fun insertModule(module: CurriculumModuleEntity) {}
    override fun getLessonsForModule(moduleId: String): Flow<List<AcademicLessonEntity>> = flowOf(emptyList())
    override suspend fun insertLesson(lesson: AcademicLessonEntity) {}

    override fun getAssignmentsForCourse(courseId: String): Flow<List<AssignmentEntity>> = flowOf(emptyList())
    override suspend fun insertAssignment(assignment: AssignmentEntity) {}
    override fun getSubmissions(assignmentId: String, studentId: String): Flow<List<AssignmentSubmissionEntity>> = flowOf(emptyList())
    override suspend fun insertSubmission(submission: AssignmentSubmissionEntity) {}
    override suspend fun updateSubmissionGrade(submissionId: String, score: Int, feedback: String) {}

    override fun getQuestionsForCourse(courseId: String): Flow<List<QuestionBankEntity>> = flowOf(questions.filter { it.courseId == courseId })
    override suspend fun insertQuestion(question: QuestionBankEntity) { questions.add(question) }
    override suspend fun insertQuestions(questions: List<QuestionBankEntity>) { this.questions.addAll(questions) }

    override fun getAssessmentsForCourse(courseId: String): Flow<List<AssessmentEntity>> = flowOf(assessments.filter { it.courseId == courseId })
    override fun getAssessmentsForSchool(schoolId: String): Flow<List<AssessmentEntity>> = flowOf(assessments.filter { it.schoolId == schoolId })
    override fun getAssessmentById(id: String): Flow<AssessmentEntity?> = flowOf(assessments.find { it.id == id })
    override suspend fun insertAssessment(assessment: AssessmentEntity) { assessments.add(assessment) }

    override fun getAttempts(assessmentId: String, studentId: String): Flow<List<AssessmentAttemptEntity>> =
        flowOf(attempts.filter { it.assessmentId == assessmentId && it.studentId == studentId })
    override suspend fun insertAssessmentAttempt(attempt: AssessmentAttemptEntity) { attempts.add(attempt) }

    override fun getGradebookForStudent(studentId: String, orgId: String): Flow<List<GradebookRecordEntity>> = flowOf(emptyList())
    override suspend fun insertGradebookRecord(record: GradebookRecordEntity) {}

    override fun getStudentProgress(studentId: String, courseId: String): Flow<StudentProgressEntity?> = flowOf(null)
    override suspend fun insertStudentProgress(progress: StudentProgressEntity) {}

    override fun getBadgesForStudent(studentId: String): Flow<List<AchievementBadgeEntity>> = flowOf(emptyList())
    override suspend fun insertBadge(badge: AchievementBadgeEntity) {}

    override fun getLearningPaths(orgId: String): Flow<List<LearningPathEntity>> = flowOf(emptyList())
    override suspend fun insertLearningPath(path: LearningPathEntity) {}

    override fun getPrerequisites(targetCourseId: String): Flow<List<PrerequisiteEntity>> = flowOf(emptyList())
    override suspend fun insertPrerequisite(prerequisite: PrerequisiteEntity) {}

    override fun getRecommendationsForStudent(studentId: String): Flow<List<SmartRecommendationEntity>> = flowOf(emptyList())
    override suspend fun insertRecommendation(recommendation: SmartRecommendationEntity) {}

    override fun getOfflineDownloads(courseId: String): Flow<List<OfflineContentDownloadEntity>> = flowOf(emptyList())
    override suspend fun insertOfflineDownload(download: OfflineContentDownloadEntity) {}
}

class FakeCourseDao : CourseDao {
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

class FakeSyncDao : SyncDao {
    val items = mutableListOf<SyncQueueEntity>()
    override fun getAllPendingSyncItems(userId: String, sessionId: String): Flow<List<SyncQueueEntity>> = kotlinx.coroutines.flow.flowOf(items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId })
    override suspend fun getPendingSyncItemsList(userId: String, sessionId: String): List<SyncQueueEntity> = items.filter { it.ownerUserId == userId && it.ownerSessionId == sessionId }
    override suspend fun insertSyncItem(item: SyncQueueEntity) { items.add(item) }
    override suspend fun deleteSyncItem(id: String) { items.removeAll { it.id == id } }
    override suspend fun clearAll() { items.clear() }
}

class FakeRtiqaApiService : RtiqaApiService {
    override suspend fun login(request: LoginRequestDto): Response<AuthResponseDto> = throw NotImplementedError()
    override suspend fun register(request: RegisterRequestDto): Response<AuthResponseDto> = throw NotImplementedError()
    override suspend fun getUserProfile(): Response<NetworkUserDto> = throw NotImplementedError()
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
        Response.success(emptyList<com.rtiqa.core.network.api.NetworkCurriculumFrameworkDto>())
    override suspend fun enrollInCourse(courseId: String): Response<com.rtiqa.core.network.api.NetworkEnrollResponseDto> =
        throw NotImplementedError()
    override suspend fun getCourseUnits(courseId: String) =
        Response.success(emptyList<com.rtiqa.core.network.api.NetworkCourseUnitDto>())
    override suspend fun createCourse(request: com.rtiqa.core.network.api.NetworkCreateCourseRequestDto): Response<NetworkCourseDto> =
        throw NotImplementedError()
    override suspend fun createCourseUnit(
        courseId: String,
        request: com.rtiqa.core.network.api.NetworkCreateUnitRequestDto
    ): Response<com.rtiqa.core.network.api.NetworkCourseUnitDto> =
        throw NotImplementedError()
    override suspend fun createLesson(
        courseId: String,
        request: com.rtiqa.core.network.api.NetworkCreateLessonRequestDto
    ): Response<NetworkLessonDto> =
        throw NotImplementedError()
    override suspend fun getCourse(courseId: String): Response<NetworkCourseDto> = throw NotImplementedError()
    override suspend fun getCourseLessons(courseId: String): Response<List<NetworkLessonDto>> = Response.success(emptyList())
    override suspend fun getLesson(courseId: String, lessonId: String): Response<NetworkLessonDto> = throw NotImplementedError()
    override suspend fun completeLesson(courseId: String, lessonId: String): Response<LessonCompletionResponseDto> =
        Response.success(LessonCompletionResponseDto(true, lessonId, courseId, true, 100.0f, 1, 1))
    override suspend fun updateLessonProgress(courseId: String, lessonId: String, request: com.rtiqa.core.network.api.LessonProgressRequestDto): Response<com.rtiqa.core.network.api.LessonProgressResponseDto> =
        Response.success(LessonCompletionResponseDto(true, lessonId, courseId, true, 100.0f, 1, 1))
    override suspend fun syncOfflineData(payload: NetworkSyncPayloadDto): Response<NetworkSyncResponseDto> = throw NotImplementedError()
    override suspend fun getClassGradebook(classId: String): Response<ClassGradebookDto> = throw NotImplementedError()
    override suspend fun getAcademicClasses(): Response<List<AcademicClassDto>> = throw NotImplementedError()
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


class QuizRepositoryImplTest {

    private lateinit var fakeDao: FakeAcademicDao
    private lateinit var fakeSyncDao: FakeSyncDao
    private lateinit var offlineSyncManager: OfflineSyncManager
    private lateinit var repository: QuizRepositoryImpl

    @Before
    fun setUp() {
        fakeDao = FakeAcademicDao()
        fakeSyncDao = FakeSyncDao()
        val testSecurityManager = object : SecurityManager {
            override fun putEncryptedString(key: String, value: String) {}
            override fun getEncryptedString(key: String, defaultValue: String?): String? =
                if (key == "user_id") "user_123" else defaultValue
            override fun removeKey(key: String) {}
            override fun clearAll() {}
        }
        offlineSyncManager = OfflineSyncManager(
            apiService = FakeRtiqaApiService(),
            courseDao = FakeCourseDao(),
            syncDao = fakeSyncDao,
            syncMutex = kotlinx.coroutines.sync.Mutex(),
            sessionStore = object : RestSessionStore {
                var _sessionId: String? = "test_session_id"
                override fun saveSession(token: String, organizationId: String?) {}
                override fun getSessionToken() = null
                override fun getActiveOrganizationId() = null
                override fun updateActiveOrganizationId(organizationId: String?) {}
                override fun generateAndSaveSessionId() = "new_id".also { _sessionId = it }
                override fun getSessionId() = _sessionId
                override fun clearSession() { _sessionId = null }
            },
            securityManager = testSecurityManager
        )
        repository = QuizRepositoryImpl(
            academicDao = fakeDao,
            offlineSyncManager = offlineSyncManager,
            currentUserIdProvider = { "user_123" }
        )
    }

    @Test    fun getQuizzesForCourse_returnsDefaultWhenDbEmpty() = runTest {
        val quizzes = repository.getQuizzesForCourse("c1").first()
        assertEquals(1, quizzes.size)
        assertEquals("quiz_c1", quizzes[0].id)
        assertEquals(70, quizzes[0].passingScorePercent)
    }

    @Test
    fun saveQuiz_persistsAssessmentAndQuestionsInDao() = runTest {
        val newQuiz = Quiz(
            id = "quiz_save_1",
            courseId = "c2",
            title = "Test Saved Quiz",
            questions = listOf(
                Question("q1", "What is Room?", listOf("Database", "Network"), 0, type = QuestionType.MULTIPLE_CHOICE)
            ),
            passingScorePercent = 80,
            durationMinutes = 10,
            timeLimitSeconds = 600
        )

        val saveResult = repository.saveQuiz(newQuiz)
        assertTrue(saveResult is RtiqaResult.Success)

        val quizzes = repository.getQuizzesForCourse("c2").first()
        assertEquals(1, quizzes.size)
        assertEquals("Test Saved Quiz", quizzes[0].title)
    }

    @Test
    fun submitQuizResult_calculatesPercentagePassesAndEnqueuesOfflineAction() = runTest {
        val result = repository.submitQuizResult("quiz_c1", 3, 4) // 75% -> passed
        assertTrue(result is RtiqaResult.Success)

        val quizResult = (result as RtiqaResult.Success).data
        assertEquals(75, quizResult.scorePercent)
        assertTrue(quizResult.isPassed)
        assertEquals("user_123", quizResult.studentId)

        val queuedItems = fakeSyncDao.items
        assertEquals(1, queuedItems.size)
        assertEquals("SUBMIT_QUIZ_RESULT", queuedItems[0].actionType)
        assertTrue(queuedItems[0].payloadJson.contains("\"isPassed\":true"))
        assertEquals("user_123", queuedItems[0].ownerUserId)
        assertEquals("test_session_id", queuedItems[0].ownerSessionId)
    }
}
