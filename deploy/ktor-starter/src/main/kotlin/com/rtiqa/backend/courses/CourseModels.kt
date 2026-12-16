package com.rtiqa.backend.courses

import kotlinx.serialization.Serializable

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
    val discipline: String? = "MATH"
)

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
    val targetAgeGroup: String = "ALL",
    val discipline: String = "MATH",
    val isBookmarked: Boolean = false,
    val isOfflineDownloadable: Boolean = true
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
    val skillsGained: String? = null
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
    val skillsGained: String? = null
)

sealed class CreateLessonResult {
    data class Success(val lesson: LessonResponseDto) : CreateLessonResult()
    object CourseNotFound : CreateLessonResult()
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
