package com.rtiqa.backend.courses

import kotlinx.serialization.Serializable
import java.net.URI

object CourseValidation {
    val VALID_PROGRAM_TYPES = setOf("SCHOOL", "UNIVERSITY", "VOCATIONAL", "SELF_PACED")
    val VALID_CONTENT_STATUSES = setOf("PUBLISHED", "DRAFT", "IN_REVIEW", "COMING_SOON", "ARCHIVED")
    val VALID_LESSON_TYPES = setOf("INTERACTIVE", "VIDEO", "AUDIO", "READING", "SIMULATION", "EXERCISE")
    val VALID_VERIFICATION_STATUSES = setOf("VERIFIED", "REVIEW_PENDING", "UNVERIFIED")
    val VALID_AVAILABILITY_STATUSES = setOf("AVAILABLE", "IN_REVIEW", "COMING_SOON")
    private val COUNTRY_CODE_REGEX = Regex("^[A-Z]{2}$")
    private val FRAMEWORK_CODE_REGEX = Regex("^[A-Z0-9][A-Z0-9_-]{2,99}$")

    fun isValidFrameworkCode(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return FRAMEWORK_CODE_REGEX.matches(raw.trim().uppercase())
    }

    fun isSafeHttpUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        val trimmed = raw.trim()
        if (trimmed.length > 2048 || trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun normalizeCountryCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val upper = raw.trim().uppercase()
        return if (COUNTRY_CODE_REGEX.matches(upper)) upper else null
    }

    fun isValidCountryCode(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        return COUNTRY_CODE_REGEX.matches(raw.trim().uppercase())
    }
}

data class CourseFilterParams(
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
    val includeDrafts: Boolean = false,
    val search: String? = null
)

@Serializable
data class CreateCourseRequestDto(
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val difficulty: String? = null,
    val level: String? = null,
    val durationMinutes: Int? = null,
    val iconUrl: String? = null,
    val imageUrl: String? = null,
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

@Serializable
data class UpdateCourseRequestDto(
    val title: String? = null,
    val description: String? = null,
    val category: String? = null,
    val difficulty: String? = null,
    val level: String? = null,
    val durationMinutes: Int? = null,
    val iconUrl: String? = null,
    val titleEn: String? = null,
    val descriptionEn: String? = null,
    val targetAgeGroup: String? = null,
    val discipline: String? = null,
    val contentStatus: String? = null,
    val isOfflineDownloadable: Boolean? = null,
    val programType: String? = null,
    val countryCode: String? = null,
    val educationSystem: String? = null,
    val stage: String? = null,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String? = null,
    val curriculumFrameworkId: String? = null
)

@Serializable
data class CourseUnitDto(
    val id: String,
    val courseId: String,
    val titleAr: String,
    val titleEn: String? = null,
    val descriptionAr: String = "",
    val descriptionEn: String? = null,
    val unitOrder: Int,
    val lessonCount: Int = 0
)

@Serializable
data class CreateCourseUnitRequestDto(
    val titleAr: String,
    val titleEn: String? = null,
    val descriptionAr: String? = null,
    val descriptionEn: String? = null,
    val unitOrder: Int? = null
)

@Serializable
data class CurriculumFrameworkDto(
    val id: String,
    val code: String,
    val countryCode: String? = null,
    val educationSystem: String,
    val programType: String,
    val stage: String,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String = "",
    val descriptionEn: String = "",
    val availabilityStatus: String,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String = "UNVERIFIED",
    val publishedCoursesCount: Int = 0
)

@Serializable
data class CreateCurriculumFrameworkRequestDto(
    val code: String,
    val countryCode: String? = null,
    val educationSystem: String,
    val programType: String = "SCHOOL",
    val stage: String,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String = "ar",
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String? = "",
    val descriptionEn: String? = "",
    val availabilityStatus: String = "COMING_SOON",
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String = "UNVERIFIED",
    val sortOrder: Int = 0
)

@Serializable
data class UpdateCurriculumFrameworkRequestDto(
    val countryCode: String? = null,
    val educationSystem: String? = null,
    val programType: String? = null,
    val stage: String? = null,
    val gradeLevel: String? = null,
    val semester: String? = null,
    val languageCode: String? = null,
    val titleAr: String? = null,
    val titleEn: String? = null,
    val descriptionAr: String? = null,
    val descriptionEn: String? = null,
    val availabilityStatus: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null,
    val verificationStatus: String? = null,
    val sortOrder: Int? = null
)

sealed class CreateFrameworkResult {
    data class Success(val framework: CurriculumFrameworkDto) : CreateFrameworkResult()
    object DuplicateCode : CreateFrameworkResult()
}

sealed class UpdateFrameworkResult {
    data class Success(val framework: CurriculumFrameworkDto) : UpdateFrameworkResult()
    object NotFound : UpdateFrameworkResult()
}

class InvalidCurriculumFrameworkException(message: String) : IllegalArgumentException(message)

@Serializable
data class CourseResponseDto(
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
    val units: List<CourseUnitDto> = emptyList()
)

@Serializable
data class LessonResponseDto(
    val id: String,
    val courseId: String,
    val title: String,
    val content: String,
    val moduleOrder: Int,
    val estimatedMinutes: Int,
    val isCompleted: Boolean = false,
    val titleEn: String? = null,
    val contentEn: String? = null,
    val lessonType: String = "INTERACTIVE",
    val videoUrl: String? = null,
    val audioUrl: String? = null,
    val interactivePayloadJson: String? = null,
    val skillsGained: String? = null,
    val unitId: String? = null,
    val topicTag: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null
)

@Serializable
data class CompleteLessonRequestDto(
    val completed: Boolean? = null,
    val score: Int? = null,
    val fraction: Double? = null
)

@Serializable
data class CreateLessonRequestDto(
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

@Serializable
data class UpdateLessonRequestDto(
    val title: String? = null,
    val content: String? = null,
    val moduleOrder: Int? = null,
    val estimatedMinutes: Int? = null,
    val audioUrl: String? = null,
    val titleEn: String? = null,
    val contentEn: String? = null,
    val lessonType: String? = null,
    val videoUrl: String? = null,
    val interactivePayloadJson: String? = null,
    val skillsGained: String? = null,
    val unitId: String? = null,
    val topicTag: String? = null,
    val licenseType: String? = null,
    val sourceAttribution: String? = null,
    val sourceUrl: String? = null
)

@Serializable
data class EnrollCourseResponseDto(
    val success: Boolean,
    val courseId: String,
    val status: String,
    val alreadyEnrolled: Boolean = false
)

sealed class EnrollCourseResult {
    data class Success(val enrollment: EnrollCourseResponseDto) : EnrollCourseResult()
    object CourseNotFound : EnrollCourseResult()
    object CourseNotPublished : EnrollCourseResult()
}

sealed class CreateLessonResult {
    data class Success(val lesson: LessonResponseDto) : CreateLessonResult()
    object CourseNotFound : CreateLessonResult()
    object InvalidUnit : CreateLessonResult()
}

sealed class UpdateLessonResult {
    data class Success(val lesson: LessonResponseDto) : UpdateLessonResult()
    object CourseNotFound : UpdateLessonResult()
    object LessonNotFound : UpdateLessonResult()
    object InvalidUnit : UpdateLessonResult()
}

sealed class CreateUnitResult {
    data class Success(val unit: CourseUnitDto) : CreateUnitResult()
    object CourseNotFound : CreateUnitResult()
}

sealed class GetLessonResult {
    data class Success(val lesson: LessonResponseDto) : GetLessonResult()
    object CourseNotFound : GetLessonResult()
    object LessonNotFound : GetLessonResult()
}

@Serializable
data class LessonCompletionResponseDto(
    val success: Boolean,
    val lessonId: String,
    val courseId: String,
    val completed: Boolean,
    val courseProgressPercent: Float,
    val completedLessons: Int,
    val totalLessons: Int
)

sealed class CompleteLessonResult {
    data class Success(val completion: LessonCompletionResponseDto) : CompleteLessonResult()
    object CourseNotFound : CompleteLessonResult()
    object LessonNotFound : CompleteLessonResult()
    object NotEnrolled : CompleteLessonResult()
}

@Serializable
data class LearningPathDto(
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
    val courses: List<CourseResponseDto> = emptyList(),
    val organizationId: String = ""
)

@Serializable
data class LearningResumeDto(
    val courseId: String,
    val courseTitle: String,
    val lastLessonId: String,
    val lastLessonTitle: String,
    val lastPositionSeconds: Int,
    val progressPercent: Float,
    val updatedAt: Long
)

@Serializable
data class SaveResumeRequestDto(
    val lastLessonId: String,
    val lastPositionSeconds: Int = 0
)

@Serializable
data class LearningRecommendationDto(
    val courseId: String,
    val titleAr: String,
    val titleEn: String,
    val category: String,
    val level: String,
    val reasonAr: String,
    val reasonEn: String,
    val matchScore: Int
)

@Serializable
data class SkillMasteryDto(
    val skillCode: String,
    val skillNameAr: String,
    val skillNameEn: String,
    val discipline: String,
    val masteryScore: Int
)

@Serializable
data class BookmarkActionResponseDto(
    val success: Boolean,
    val courseId: String,
    val isBookmarked: Boolean,
    val message: String
)

@Serializable
data class ErrorResponseDto(
    val status: Int,
    val message: String
)
