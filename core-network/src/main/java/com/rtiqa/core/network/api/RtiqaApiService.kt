package com.rtiqa.core.network.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/** Local OkHttp metadata. Never put the session ID into a URL, header or body. */
class GameSyncSession(val id: String) {
    init { require(id.isNotBlank()) }
    override fun toString() = "GameSyncSession(redacted)"
}

data class NetworkUserDto(
    val id: String,
    val email: String,
    val name: String,
    val streakCount: Int,
    val totalXp: Int,
    val coins: Int = 0,
    val childSafety: NetworkChildSafetyDto? = null
)

data class LoginRequestDto(
    val email: String,
    @param:com.squareup.moshi.Json(name = "password") val passwordHash: String
) { override fun toString() = "Credentials(redacted)" }

data class RegisterRequestDto(
    val name: String,
    val email: String,
    @param:com.squareup.moshi.Json(name = "password") val passwordHash: String
) { override fun toString() = "Credentials(redacted)" }

data class AuthResponseDto(
    val token: String = "",
    val user: NetworkUserDto? = null,
    val organization_id: String? = null,
    val refresh_token: String? = null,
    val confirmationRequired: Boolean = false
) { override fun toString() = "AuthResponseDto(redacted)" }

data class NetworkCourseUnitDto(
    val id: String,
    val courseId: String,
    val titleAr: String,
    val titleEn: String? = null,
    val descriptionAr: String = "",
    val descriptionEn: String? = null,
    val unitOrder: Int = 1,
    val lessonCount: Int = 0
)

data class NetworkCurriculumFrameworkDto(
    val id: String,
    val code: String,
    val countryCode: String? = null,
    val educationSystem: String,
    val programType: String = "SCHOOL",
    val stage: String = "ALL",
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String = "ar",
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String = "",
    val descriptionEn: String = "",
    val availabilityStatus: String = "COMING_SOON",
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String = "UNVERIFIED",
    val publishedCoursesCount: Int = 0
)

data class NetworkEnrollResponseDto(
    val success: Boolean,
    val courseId: String,
    val status: String,
    val alreadyEnrolled: Boolean = false
)

data class NetworkCreateCourseRequestDto(
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val difficulty: String? = null,
    val durationMinutes: Int? = null,
    val iconUrl: String? = null,
    val titleEn: String? = null,
    val descriptionEn: String? = null,
    val targetAgeGroup: String? = "ALL",
    val discipline: String? = "MATH",
    val contentStatus: String? = "PUBLISHED",
    val isOfflineDownloadable: Boolean = true,
    val programType: String? = "SELF_PACED",
    val countryCode: String? = null,
    val educationSystem: String? = null,
    val stage: String? = null,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String? = "ar",
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String? = "UNVERIFIED",
    val curriculumFrameworkId: String? = null
)

data class NetworkCreateUnitRequestDto(
    val titleAr: String,
    val titleEn: String? = null,
    val descriptionAr: String? = null,
    val descriptionEn: String? = null,
    val unitOrder: Int? = null
)

data class NetworkCreateLessonRequestDto(
    val title: String,
    val content: String? = null,
    val moduleOrder: Int? = null,
    val estimatedMinutes: Int? = null,
    val audioUrl: String? = null,
    val titleEn: String? = null,
    val contentEn: String? = null,
    val lessonType: String? = "INTERACTIVE",
    val videoUrl: String? = null,
    val interactivePayloadJson: String? = null,
    val skillsGained: String? = null,
    val unitId: String? = null,
    val topicTag: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null
)

data class NetworkCourseDto(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val difficulty: String,
    val totalModules: Int,
    val completedModules: Int,
    val progressPercent: Float,
    val titleEn: String? = null,
    val descriptionEn: String? = null,
    val durationMinutes: Int = 0,
    val iconUrl: String? = null,
    val targetAgeGroup: String = "ALL",
    val discipline: String = "MATH",
    val contentStatus: String = "PUBLISHED",
    val isBookmarked: Boolean = false,
    val isEnrolled: Boolean = false,
    val isOfflineDownloadable: Boolean = true,
    val programType: String = "SELF_PACED",
    val countryCode: String? = null,
    val educationSystem: String? = null,
    val stage: String? = null,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String = "ar",
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String = "UNVERIFIED",
    val curriculumFrameworkId: String? = null,
    val units: List<NetworkCourseUnitDto> = emptyList()
)

data class NetworkLessonDto(
    val id: String,
    val courseId: String,
    val title: String,
    val content: String,
    val moduleOrder: Int,
    val estimatedMinutes: Int = 10,
    val isCompleted: Boolean = false,
    val audioUrl: String? = null,
    val titleEn: String? = null,
    val contentEn: String? = null,
    val lessonType: String = "INTERACTIVE",
    val videoUrl: String? = null,
    val interactivePayloadJson: String? = null,
    val skillsGained: String? = null,
    val unitId: String? = null,
    val topicTag: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null
)

data class NetworkLearningPathDto(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val targetDiscipline: String,
    val targetLevel: String,
    val targetAgeGroup: String,
    val totalCourses: Int,
    val estimatedTotalHours: Int,
    val iconName: String = "school",
    val status: String = "PUBLISHED",
    val courses: List<NetworkCourseDto> = emptyList(),
    val organizationId: String = ""
)

data class NetworkLearningResumeDto(
    val courseId: String,
    val courseTitle: String,
    val lastLessonId: String,
    val lastLessonTitle: String,
    val lastPositionSeconds: Int,
    val progressPercent: Float,
    val updatedAt: Long
)

data class NetworkSaveResumeRequestDto(
    val lastLessonId: String,
    val lastPositionSeconds: Int = 0
)

data class NetworkLearningRecommendationDto(
    val courseId: String,
    val titleAr: String,
    val titleEn: String,
    val category: String,
    val level: String,
    val reasonAr: String,
    val reasonEn: String,
    val matchScore: Int
)

data class NetworkSkillMasteryDto(
    val skillCode: String,
    val skillNameAr: String,
    val skillNameEn: String,
    val discipline: String,
    val masteryScore: Int
)

data class NetworkBookmarkActionResponseDto(
    val success: Boolean,
    val courseId: String,
    val isBookmarked: Boolean,
    val message: String
)

data class LessonCompletionResponseDto(
    val success: Boolean,
    val lessonId: String,
    val courseId: String,
    val completed: Boolean,
    val courseProgressPercent: Float,
    val completedLessons: Int,
    val totalLessons: Int
)

typealias LessonProgressResponseDto = LessonCompletionResponseDto

data class LessonProgressRequestDto(
    val completed: Boolean? = true,
    val score: Int? = null,
    val fraction: Double? = null
)

data class NetworkSyncPayloadDto(
    val userId: String,
    val progressUpdates: List<Map<String, String>>,
    val lastSyncedTimestamp: Long
)

data class NetworkSyncResponseDto(
    val success: Boolean,
    val syncedAt: Long,
    val serverMessage: String
)

data class GradebookStudentDto(
    val studentId: String,
    val displayName: String,
    val studentNumber: String? = null
)

data class GradebookAssessmentDto(
    val assessmentId: String,
    val title: String,
    val maxScore: Double,
    val weight: Double? = null
)

data class GradebookScoreDto(
    val studentId: String,
    val assessmentId: String,
    val score: Double? = null
)

data class ClassGradebookDto(
    val classId: String,
    val students: List<GradebookStudentDto>,
    val assessments: List<GradebookAssessmentDto>,
    val scores: List<GradebookScoreDto>
)

data class AcademicClassDto(
    val id: String,
    val name: String,
    val academicYear: String? = null,
    val term: String? = null
)

/**
 * Production Retrofit interface for Rtiqa remote backend services.
 */
interface RtiqaApiService {

    @POST("api/v1/auth/login")
    suspend fun login(
        @Body request: LoginRequestDto
    ): Response<AuthResponseDto>

    @POST("api/v1/auth/register")
    suspend fun register(
        @Body request: RegisterRequestDto
    ): Response<AuthResponseDto>

    @GET("api/v1/user/profile")
    suspend fun getUserProfile(): Response<NetworkUserDto>

    @GET("api/v1/courses")
    suspend fun getCourses(
        @Query("category") category: String? = null,
        @Query("programType") programType: String? = null,
        @Query("countryCode") countryCode: String? = null,
        @Query("educationSystem") educationSystem: String? = null,
        @Query("stage") stage: String? = null,
        @Query("gradeLevel") gradeLevel: String? = null,
        @Query("semester") semester: String? = null,
        @Query("ageGroup") ageGroup: String? = null,
        @Query("discipline") discipline: String? = null,
        @Query("language") language: String? = null,
        @Query("bookmarkedOnly") bookmarkedOnly: Boolean? = null,
        @Query("search") search: String? = null
    ): Response<List<NetworkCourseDto>>

    @GET("api/v1/courses/curricula")
    suspend fun getCurriculumFrameworks(
        @Query("programType") programType: String? = null,
        @Query("countryCode") countryCode: String? = null
    ): Response<List<NetworkCurriculumFrameworkDto>>

    @POST("api/v1/courses")
    suspend fun createCourse(
        @Body request: NetworkCreateCourseRequestDto
    ): Response<NetworkCourseDto>

    @GET("api/v1/courses/{courseId}")
    suspend fun getCourse(
        @Path("courseId") courseId: String
    ): Response<NetworkCourseDto>

    @POST("api/v1/courses/{courseId}/enroll")
    suspend fun enrollInCourse(
        @Path("courseId") courseId: String
    ): Response<NetworkEnrollResponseDto>

    @GET("api/v1/courses/{courseId}/units")
    suspend fun getCourseUnits(
        @Path("courseId") courseId: String
    ): Response<List<NetworkCourseUnitDto>>

    @POST("api/v1/courses/{courseId}/units")
    suspend fun createCourseUnit(
        @Path("courseId") courseId: String,
        @Body request: NetworkCreateUnitRequestDto
    ): Response<NetworkCourseUnitDto>

    @GET("api/v1/courses/{courseId}/lessons")
    suspend fun getCourseLessons(
        @Path("courseId") courseId: String
    ): Response<List<NetworkLessonDto>>

    @POST("api/v1/courses/{courseId}/lessons")
    suspend fun createLesson(
        @Path("courseId") courseId: String,
        @Body request: NetworkCreateLessonRequestDto
    ): Response<NetworkLessonDto>

    @GET("api/v1/courses/{courseId}/lessons/{lessonId}")
    suspend fun getLesson(
        @Path("courseId") courseId: String,
        @Path("lessonId") lessonId: String
    ): Response<NetworkLessonDto>

    @POST("api/v1/courses/{courseId}/lessons/{lessonId}/complete")
    suspend fun completeLesson(
        @Path("courseId") courseId: String,
        @Path("lessonId") lessonId: String
    ): Response<LessonCompletionResponseDto>

    @POST("api/v1/courses/{courseId}/lessons/{lessonId}/progress")
    suspend fun updateLessonProgress(
        @Path("courseId") courseId: String,
        @Path("lessonId") lessonId: String,
        @Body request: LessonProgressRequestDto = LessonProgressRequestDto()
    ): Response<LessonProgressResponseDto>

    @POST("api/v1/sync")
    suspend fun syncOfflineData(
        @Body payload: NetworkSyncPayloadDto
    ): Response<NetworkSyncResponseDto>

    @PUT("api/v1/user/child-safety")
    suspend fun updateChildSafety(
        @Body dto: NetworkChildSafetyDto
    ): Response<NetworkChildSafetyDto>

    @GET("api/v1/user/export")
    suspend fun exportUserData(): Response<NetworkUserDataExportDto>

    @DELETE("api/v1/user/account")
    suspend fun deleteUserAccount(): Response<NetworkDeleteAccountResponseDto>

    @retrofit2.http.Headers("X-No-Auth: 1")
    @GET("api/v1/ai/daily")
    suspend fun dailyTutor(): Response<Map<String, NetworkAiGenerateResponse>>

    @GET("api/v1/ai/availability")
    suspend fun tutorAvailability(@Tag owner: TutorSession): Response<TutorAvailability>

    @POST("api/v1/ai/generate")
    suspend fun generateAiGuidance(
        @Body request: NetworkAiGenerateRequest,
        @Tag owner: TutorSession
    ): Response<NetworkAiGenerateResponse>

    @GET("api/v1/classes/{classId}/gradebook")
    suspend fun getClassGradebook(
        @Path("classId") classId: String
    ): Response<ClassGradebookDto>

    @GET("api/v1/classes")
    suspend fun getAcademicClasses(): Response<List<AcademicClassDto>>

    @GET("api/v1/tournaments")
    suspend fun getTournaments(
        @Query("scope") scope: String? = null,
        @Query("category") category: String? = null,
        @Query("status") status: String? = null
    ): Response<List<NetworkTournamentDto>>

    @GET("api/v1/tournaments/{tournamentId}")
    suspend fun getTournament(
        @Path("tournamentId") tournamentId: String
    ): Response<NetworkTournamentDto>

    @GET("api/v1/tournaments/{tournamentId}/questions")
    suspend fun getTournamentQuestions(
        @Path("tournamentId") tournamentId: String
    ): Response<List<NetworkTournamentQuestionDto>>

    @POST("api/v1/tournaments/{tournamentId}/register")
    suspend fun registerForTournament(
        @Path("tournamentId") tournamentId: String
    ): Response<NetworkTournamentRegisterResponseDto>

    @POST("api/v1/tournaments/{tournamentId}/submit")
    suspend fun submitTournamentAnswers(
        @Path("tournamentId") tournamentId: String,
        @Body request: NetworkTournamentSubmitRequestDto
    ): Response<NetworkTournamentSubmitResponseDto>

    @GET("api/v1/tournaments/{tournamentId}/leaderboard")
    suspend fun getTournamentLeaderboard(
        @Path("tournamentId") tournamentId: String
    ): Response<NetworkTournamentLeaderboardDto>

    @GET("api/v1/tournaments/{tournamentId}/certificate")
    suspend fun getTournamentCertificate(
        @Path("tournamentId") tournamentId: String
    ): Response<NetworkTournamentCertificateDto>

    @GET("api/v1/tournaments/{tournamentId}/stages")
    suspend fun getTournamentStages(
        @Path("tournamentId") tournamentId: String
    ): Response<List<NetworkTournamentStageDto>>

    @POST("api/v1/tournaments/{tournamentId}/teams/register")
    suspend fun registerTeam(
        @Path("tournamentId") tournamentId: String,
        @Body request: NetworkTeamRegistrationRequestDto
    ): Response<NetworkTeamRegistrationResponseDto>

    @GET("api/v1/courses/learning-paths")
    suspend fun getLearningPaths(
        @Query("discipline") discipline: String? = null
    ): Response<List<NetworkLearningPathDto>>

    @GET("api/v1/courses/recommendations")
    suspend fun getSmartRecommendations(): Response<List<NetworkLearningRecommendationDto>>

    @GET("api/v1/courses/skills-mastery")
    suspend fun getUserSkillsMastery(): Response<List<NetworkSkillMasteryDto>>

    @POST("api/v1/courses/{courseId}/bookmark")
    suspend fun toggleCourseBookmark(
        @Path("courseId") courseId: String
    ): Response<NetworkBookmarkActionResponseDto>

    @POST("api/v1/courses/{courseId}/resume")
    suspend fun saveLearningResume(
        @Path("courseId") courseId: String,
        @Body request: NetworkSaveResumeRequestDto
    ): Response<Map<String, Boolean>>

    @GET("api/v1/courses/{courseId}/resume")
    suspend fun getLearningResume(
        @Path("courseId") courseId: String
    ): Response<NetworkLearningResumeDto>

    @POST("api/v1/games/records/sync")
    suspend fun syncGameRecords(
        @Body request: NetworkGameSyncBatchRequestDto,
        @Tag session: GameSyncSession
    ): Response<NetworkGameSyncBatchResponseDto>

    @GET("api/v1/games/records")
    suspend fun getGameRecords(
        @Tag session: GameSyncSession,
        @Query("limit") limit: Int = 50
    ): Response<NetworkGameHistoryResponseDto>
}

data class NetworkChildSafetyDto(
    val isChildMode: Boolean = true,
    val parentConsentVerified: Boolean = false,
    val maxDailyMinutes: Int = 60,
    val contentFilterLevel: String = "STRICT"
)

data class NetworkUserDataExportDto(
    val userId: String,
    val exportedAt: Long,
    val email: String,
    val name: String,
    val childSafety: NetworkChildSafetyDto? = null,
    val totalXp: Int = 0,
    val streakDays: Int = 0,
    val gameRecordsCount: Int = 0,
    val challengeRecordsCount: Int = 0,
    val skillsCount: Int = 0,
    val gdprNotice: String = "Generated according to GDPR Article 20 Right to Data Portability and COPPA protection"
)

data class NetworkDeleteAccountResponseDto(
    val success: Boolean,
    val message: String
)

/** Local dispatch guard. This metadata never becomes a header or JSON field. */
class TutorSession(val id: String, val org: String?) {
    init { require(id.isNotBlank()) }
    override fun toString() = "TutorSession(redacted)"
}

data class TutorAvailability(val available: Boolean, val schoolReview: Boolean = false)
data class TutorHistoryTurn(val question: String, val answer: String)

data class NetworkAiGenerateRequest(
    val prompt: String,
    val isArabic: Boolean = true,
    val level: String = "STANDARD",
    val lessonId: String? = null,
    val history: List<TutorHistoryTurn> = emptyList(),
    val imageJpeg: String? = null,
    val shareWithTutor: Boolean = false
) {
    override fun toString() = "NetworkAiGenerateRequest(redacted)"
}

data class NetworkAiGenerateResponse(
    val text: String,
    val model: String,
    val isServerProcessed: Boolean,
    val expected: String? = null,
    val hint: String? = null
) {
    override fun toString() = "NetworkAiGenerateResponse(redacted)"
}

data class NetworkTournamentDto(
    val id: String,
    val slug: String,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val scope: String = "GLOBAL",
    val category: String = "MATH",
    val ageGroup: String = "ALL",
    val status: String = "ACTIVE",
    val startTime: Long,
    val endTime: Long,
    val durationMinutes: Int = 15,
    val totalQuestions: Int = 5,
    val rewardXp: Int = 500,
    val rewardCoins: Int = 50,
    val badgeId: String? = null,
    val requiresParentConsent: Boolean = false,
    val isRegistered: Boolean = false,
    val userStatus: String? = null,
    val userScore: Int? = null,
    val userRank: Int? = null
)

data class NetworkTournamentQuestionDto(
    val id: String,
    val tournamentId: String,
    val questionIndex: Int,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val points: Int
)

data class NetworkTournamentRegisterResponseDto(
    val success: Boolean,
    val tournamentId: String,
    val participantStatus: String,
    val message: String
)

data class NetworkTournamentSubmitRequestDto(
    val answers: Map<String, Int> = emptyMap(),
    val timeTakenSeconds: Int = 0
)

data class NetworkTournamentSubmitResponseDto(
    val success: Boolean,
    val tournamentId: String,
    val score: Int,
    val maxScore: Int,
    val correctCount: Int,
    val totalQuestions: Int,
    val timeTakenSeconds: Int,
    val rank: Int,
    val xpEarned: Int,
    val coinsEarned: Int,
    val badgeEarned: String? = null,
    val certificateId: String? = null,
    val isChildMasked: Boolean = false,
    val message: String
)

data class NetworkLeaderboardEntryDto(
    val rank: Int,
    val displayName: String,
    val isChildMasked: Boolean = false,
    val score: Int,
    val timeTakenSeconds: Int,
    val badgeId: String? = null,
    val isCurrentUser: Boolean = false
)

data class NetworkTournamentLeaderboardDto(
    val tournamentId: String,
    val titleAr: String,
    val titleEn: String,
    val totalParticipants: Int,
    val entries: List<NetworkLeaderboardEntryDto>,
    val currentUserEntry: NetworkLeaderboardEntryDto? = null
)

data class NetworkTournamentCertificateDto(
    val certificateId: String,
    val tournamentTitleAr: String,
    val tournamentTitleEn: String,
    val recipientName: String,
    val rank: Int,
    val score: Int,
    val issuedAt: Long,
    val verificationUrl: String,
    val authenticityHash: String
)

data class NetworkTournamentStageDto(
    val id: String,
    val tournamentId: String,
    val stageName: String,
    val stageIndex: Int,
    val startTime: Long,
    val endTime: Long,
    val passingScore: Int,
    val maxQualifiers: Int,
    val isCurrent: Boolean = false
)

data class NetworkTeamRegistrationRequestDto(
    val teamName: String,
    val memberUserIds: List<String> = emptyList()
)

data class NetworkTeamRegistrationResponseDto(
    val success: Boolean,
    val teamId: String,
    val teamName: String,
    val message: String
)

data class NetworkGameItemTelemetryDto(
    val itemId: String = "",
    val selectedAnswer: String = "",
    val isCorrect: Boolean = false,
    val responseTimeMs: Long = 0L
)

data class NetworkGameSessionSyncItemDto(
    val sessionId: String,
    val gameType: String,
    val difficulty: String,
    val ageGroup: String = "JUNIORS",
    val correctCount: Int,
    val totalCount: Int,
    val mistakesCount: Int = 0,
    val durationSeconds: Int,
    val comboPeak: Int = 0,
    val playedAt: Long? = null,
    val recordType: String = "VERIFIED_ACHIEVEMENT",
    val items: List<NetworkGameItemTelemetryDto> = emptyList()
)

data class NetworkGameSyncBatchRequestDto(
    val rounds: List<NetworkGameSessionSyncItemDto> = emptyList()
)

data class NetworkGameSyncedSessionResultDto(
    val sessionId: String,
    val gameType: String,
    val difficulty: String,
    val ageGroup: String,
    val newlyRecorded: Boolean,
    val score: Int,
    val maxScore: Int,
    val correctCount: Int,
    val totalCount: Int,
    val mistakesCount: Int,
    val durationSeconds: Int,
    val comboPeak: Int,
    val accuracyPercent: Int,
    val xpEarned: Int,
    val coinsEarned: Int,
    val capReachedToday: Boolean,
    val diminishedRewardApplied: Boolean,
    val dayKeyUtc: String,
    val playedAt: Long,
    val isVerified: Boolean = true,
    val recordType: String = "VERIFIED_ACHIEVEMENT"
)

data class NetworkGameSyncBatchResponseDto(
    val success: Boolean,
    val results: List<NetworkGameSyncedSessionResultDto>,
    val totalXp: Int,
    val totalCoins: Int,
    val todayGameXp: Int,
    val dailyXpCap: Int = 600,
    val syncedAt: Long
)

data class NetworkGameBestScoreSummaryDto(
    val gameType: String,
    val bestScore: Int,
    val gamesPlayed: Int
)

data class NetworkGameHistoryRecordDto(
    val sessionId: String,
    val gameType: String,
    val difficulty: String,
    val ageGroup: String,
    val score: Int,
    val maxScore: Int,
    val correctCount: Int,
    val totalCount: Int,
    val mistakesCount: Int,
    val accuracyPercent: Int,
    val xpEarned: Int,
    val coinsEarned: Int,
    val durationSeconds: Int,
    val comboPeak: Int,
    val playedAt: Long,
    val dayKeyUtc: String,
    val isVerified: Boolean = true,
    val recordType: String = "VERIFIED_ACHIEVEMENT"
)

data class NetworkGameHistoryResponseDto(
    val totalXp: Int,
    val totalCoins: Int,
    val todayGameXp: Int,
    val dailyXpCap: Int = 600,
    val totalRounds: Int,
    val streakDays: Int,
    val statsByGame: List<NetworkGameBestScoreSummaryDto>,
    val records: List<NetworkGameHistoryRecordDto>
)
