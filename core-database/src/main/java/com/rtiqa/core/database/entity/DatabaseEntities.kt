package com.rtiqa.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val category: String,
    val totalLessons: Int,
    val durationMinutes: Int,
    val iconUrl: String?,
    val isDownloaded: Boolean,
    val progressPercent: Float,
    val isEnrolled: Boolean = false,
    val isBookmarked: Boolean = false,
    val schoolId: String? = null,
    val level: String = "مبتدئ",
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
    val curriculumFrameworkId: String? = null
)

@Entity(tableName = "lessons")
data class LessonEntity(
    @PrimaryKey val id: String,
    val courseId: String,
    val title: String,
    val content: String,
    val order: Int,
    val isCompleted: Boolean,
    val audioUrl: String?,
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
)

@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val email: String,
    val avatarUrl: String? = null,
    val levelXp: Int = 0,
    val streakDays: Int = 0,
    val isAdmin: Boolean = false,
    val isOfflineModeEnabled: Boolean = false,
    val schoolId: String? = null
)

@Entity(tableName = "ai_insights")
data class AiInsightEntity(
    @PrimaryKey val id: String,
    val prompt: String,
    val response: String,
    val timestamp: Long,
    val modelVersion: String
)

@Entity(
    tableName = "sync_queue",
    indices = [androidx.room.Index(value = ["ownerUserId", "ownerSessionId"])]
)
data class SyncQueueEntity(
    @PrimaryKey val id: String,
    val actionType: String,
    val payloadJson: String,
    val createdAt: Long,
    val retryCount: Int = 0,
    val ownerUserId: String,
    val ownerSessionId: String
)
