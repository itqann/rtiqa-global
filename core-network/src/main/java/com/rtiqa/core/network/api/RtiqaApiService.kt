package com.rtiqa.core.network.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

data class NetworkUserDto(
    val id: String,
    val email: String,
    val name: String,
    val streakCount: Int,
    val totalXp: Int
)

data class LoginRequestDto(
    val email: String,
    val passwordHash: String
)

data class RegisterRequestDto(
    val name: String,
    val email: String,
    val passwordHash: String
)

data class AuthResponseDto(
    val token: String,
    val user: NetworkUserDto
)

data class NetworkCourseDto(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val difficulty: String,
    val totalModules: Int,
    val completedModules: Int,
    val progressPercent: Float
)

data class NetworkLessonDto(
    val id: String,
    val courseId: String,
    val title: String,
    val content: String,
    val moduleOrder: Int,
    val estimatedMinutes: Int = 10,
    val isCompleted: Boolean = false,
    val audioUrl: String? = null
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
    val score: Int? = null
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
        @Query("category") category: String? = null
    ): Response<List<NetworkCourseDto>>

    @GET("api/v1/courses/{courseId}")
    suspend fun getCourse(
        @Path("courseId") courseId: String
    ): Response<NetworkCourseDto>

    @GET("api/v1/courses/{courseId}/lessons")
    suspend fun getCourseLessons(
        @Path("courseId") courseId: String
    ): Response<List<NetworkLessonDto>>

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

    @POST("api/v1/ai/generate")
    suspend fun generateAiGuidance(
        @Body request: NetworkAiGenerateRequest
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
}

data class NetworkChildSafetyDto(
    val isChildMode: Boolean = false,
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

data class NetworkAiGenerateRequest(
    val prompt: String,
    val isArabic: Boolean = true,
    val context: String? = null
)

data class NetworkAiGenerateResponse(
    val text: String,
    val model: String = "gemini-1.5-flash",
    val isServerProcessed: Boolean = true
)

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


