package com.rtiqa.core.domain.model

/**
 * Global program types aligned with the curriculum registry.
 */
enum class ProgramType(val code: String, val labelAr: String, val labelEn: String) {
    ALL("ALL", "الكل", "All"),
    SCHOOL("SCHOOL", "مدرسي", "School"),
    UNIVERSITY("UNIVERSITY", "جامعي", "University"),
    VOCATIONAL("VOCATIONAL", "مهني", "Vocational"),
    SELF_PACED("SELF_PACED", "تعلم ذاتي", "Self-Paced")
}

/**
 * Structured unit/module grouping lessons inside a course.
 */
data class CourseUnit(
    val id: String,
    val courseId: String,
    val titleAr: String,
    val titleEn: String? = null,
    val descriptionAr: String = "",
    val descriptionEn: String? = null,
    val unitOrder: Int = 1,
    val lessonCount: Int = 0
) {
    fun localizedTitle(isArabic: Boolean): String =
        if (isArabic) titleAr.ifBlank { titleEn.orEmpty() }
        else titleEn?.takeIf { it.isNotBlank() } ?: titleAr
}

/**
 * Global curriculum framework metadata with honest availability tracking.
 */
data class CurriculumFramework(
    val id: String,
    val code: String,
    val countryCode: String? = null,
    val educationSystem: String,
    val programType: String = "SELF_PACED",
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
) {
    val isAvailable: Boolean get() = availabilityStatus == "AVAILABLE" && publishedCoursesCount > 0
    fun localizedTitle(isArabic: Boolean): String = if (isArabic) titleAr else titleEn
    fun localizedDescription(isArabic: Boolean): String = if (isArabic) descriptionAr else descriptionEn
}

/**
 * Multi-dimensional filter criteria for browsing courses & curricula.
 */
data class CourseFilters(
    val category: String? = null,
    val programType: String? = null,
    val countryCode: String? = null,
    val educationSystem: String? = null,
    val stage: String? = null,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val ageGroup: String? = null,
    val discipline: String? = null,
    val language: String? = null,
    val bookmarkedOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
    val search: String? = null
)

/**
 * Domain entity representing an educational course.
 */
data class Course(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val totalLessons: Int,
    val durationMinutes: Int,
    val iconUrl: String? = null,
    val isDownloaded: Boolean = false,
    val progressPercent: Float = 0f,
    val isEnrolled: Boolean = false,
    val isBookmarked: Boolean = false,
    val rating: Float = 4.8f,
    val level: String = "مبتدئ",
    val titleAr: String? = null,
    val descriptionAr: String? = null,
    val schoolId: String? = null,
    val titleEn: String? = null,
    val descriptionEn: String? = null,
    val targetAgeGroup: String = "ALL",
    val discipline: String = "MATH",
    val isOfflineDownloadable: Boolean = true,
    val contentStatus: String = "PUBLISHED",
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
    val units: List<CourseUnit> = emptyList()
) {
    fun localizedTitle(isArabic: Boolean): String =
        if (isArabic) titleAr?.takeIf { it.isNotBlank() } ?: title
        else titleEn?.takeIf { it.isNotBlank() } ?: title

    fun localizedDescription(isArabic: Boolean): String =
        if (isArabic) descriptionAr?.takeIf { it.isNotBlank() } ?: description
        else descriptionEn?.takeIf { it.isNotBlank() } ?: description

    /**
     * Normalizes progressPercent across both 0..1 (local) and 0..100 (backend API) scales into 0f..1f.
     */
    fun normalizedProgress(): Float =
        if (progressPercent > 1.0f) (progressPercent / 100f).coerceIn(0f, 1f)
        else progressPercent.coerceIn(0f, 1f)

    /**
     * Business rule: Checks whether the course is 100% completed.
     */
    fun isFullyCompleted(): Boolean = normalizedProgress() >= 1.0f

    /**
     * Business rule: Returns formatted display string for estimated duration.
     */
    fun getFormattedDuration(): String {
        val hours = durationMinutes / 60
        val minutes = durationMinutes % 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }
}

/**
 * Domain entity representing a lesson within a course.
 */
data class Lesson(
    val id: String,
    val courseId: String,
    val title: String,
    val content: String,
    val order: Int,
    val isCompleted: Boolean = false,
    val audioUrl: String? = null,
    val schoolId: String? = null,
    val titleEn: String? = null,
    val contentEn: String? = null,
    val lessonType: String = "INTERACTIVE",
    val videoUrl: String? = null,
    val interactivePayloadJson: String? = null,
    val skillsGained: String? = null,
    val estimatedMinutes: Int = 15,
    val unitId: String? = null,
    val topicTag: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null
) {
    fun localizedTitle(isArabic: Boolean): String =
        if (isArabic) title else titleEn?.takeIf { it.isNotBlank() } ?: title

    fun localizedContent(isArabic: Boolean): String =
        if (isArabic) content else contentEn?.takeIf { it.isNotBlank() } ?: content
}

/**
 * Domain entity representing the user's resumed learning location.
 */
data class LearningResume(
    val courseId: String,
    val courseTitle: String,
    val lastLessonId: String,
    val lastLessonTitle: String,
    val lastPositionSeconds: Int,
    val progressPercent: Float,
    val updatedAt: Long
)

/**
 * Domain entity representing skill and competency mastery progress.
 */
data class SkillMastery(
    val skillCode: String,
    val skillNameAr: String,
    val skillNameEn: String,
    val discipline: String,
    val masteryScore: Int
)

/**
 * Domain entity representing an assessment quiz.
 */
data class Quiz(
    val id: String,
    val courseId: String,
    val title: String,
    val questions: List<Question>,
    val passingScorePercent: Int = 70,
    val durationMinutes: Int = 10,
    val timeLimitSeconds: Int = 600,
    val titleAr: String? = null,
    val schoolId: String = "school_001"
) {
    fun calculateScorePercent(userAnswers: Map<String, Int>): Int {
        if (questions.isEmpty()) return 0
        var correctCount = 0
        questions.forEach { question ->
            val userAnswer = userAnswers[question.id]
            if (userAnswer != null && userAnswer == question.correctAnswerIndex) {
                correctCount++
            }
        }
        return ((correctCount.toFloat() / questions.size) * 100).toInt()
    }

    fun isPassed(scorePercent: Int): Boolean = scorePercent >= passingScorePercent
}

/**
 * Domain entity representing a single question in a quiz.
 */
data class Question(
    val id: String,
    val text: String,
    val options: List<String>,
    val correctAnswerIndex: Int,
    val explanation: String? = null,
    val type: QuestionType = QuestionType.MULTIPLE_CHOICE,
    val textAr: String? = null,
    val optionsAr: List<String>? = null,
    val explanationAr: String? = null,
    val hint: String? = null,
    val hintAr: String? = null,
    val xpReward: Int = 10
)

/**
 * Domain entity representing a user's completed quiz attempt result.
 */
data class QuizResult(
    val id: String,
    val quizId: String,
    val courseId: String,
    val studentId: String,
    val score: Int,
    val totalQuestions: Int,
    val scorePercent: Int,
    val isPassed: Boolean,
    val completedAt: Long = System.currentTimeMillis()
)
