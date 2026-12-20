package com.rtiqa.backend.sync

import kotlinx.serialization.Serializable

@Serializable
data class SyncPayloadDto(
    val userId: String,
    val progressUpdates: List<Map<String, String>> = emptyList(),
    val lastSyncedTimestamp: Long = System.currentTimeMillis()
)

@Serializable
data class SyncResponseDto(
    val success: Boolean,
    val syncedAt: Long,
    val serverMessage: String
)

@Serializable
data class ChildSafetyDto(
    val isChildMode: Boolean = true,
    val parentConsentVerified: Boolean = false,
    val maxDailyMinutes: Int = 60,
    val contentFilterLevel: String = "STRICT"
)

@Serializable
data class UserProfileResponseDto(
    @kotlinx.serialization.SerialName("id") val userId: String,
    val email: String,
    val name: String,
    val avatarUrl: String? = null,
    val totalXp: Int = 0,
    @kotlinx.serialization.SerialName("streakCount") val streakDays: Int = 0,
    val childSafety: ChildSafetyDto? = null,
    val coins: Int = 0
)

@Serializable
data class UserDataExportDto(
    val userId: String,
    val exportedAt: Long,
    val email: String,
    val name: String,
    val childSafety: ChildSafetyDto?,
    val totalXp: Int,
    val streakDays: Int,
    val gameRecordsCount: Int = 0,
    val challengeRecordsCount: Int = 0,
    val skillsCount: Int = 0,
    val gdprNotice: String = "Generated according to GDPR Article 20 Right to Data Portability and COPPA protection"
)

@Serializable
data class DeleteAccountResponseDto(
    val success: Boolean,
    val message: String
)

@Serializable
data class AiHistoryTurn(val question: String, val answer: String)

@Serializable
data class AiGenerateRequest(
    val prompt: String,
    val isArabic: Boolean = true,
    val level: String = "STANDARD",
    val lessonId: String? = null,
    val history: List<AiHistoryTurn> = emptyList(),
    val imageJpeg: String? = null,
    val shareWithTutor: Boolean = false
) {
    override fun toString() = "AiGenerateRequest(redacted)"
}

@Serializable
data class AiGenerateResponse(
    val text: String, val model: String, val isServerProcessed: Boolean,
    val expected: String? = null, val hint: String? = null
) {
    override fun toString() = "AiGenerateResponse(redacted)"
}
