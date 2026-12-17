package com.rtiqa.backend.games

import kotlinx.serialization.Serializable

@Serializable
data class GameItemTelemetryDto(
    val itemId: String = "",
    val selectedAnswer: String = "",
    val isCorrect: Boolean = false,
    val responseTimeMs: Long = 0L
)

@Serializable
data class GameSessionSyncItemDto(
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
    val items: List<GameItemTelemetryDto> = emptyList()
)

@Serializable
data class GameSyncBatchRequestDto(
    val rounds: List<GameSessionSyncItemDto> = emptyList()
)

@Serializable
data class GameSyncedSessionResultDto(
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

@Serializable
data class GameSyncBatchResponseDto(
    val success: Boolean,
    val results: List<GameSyncedSessionResultDto>,
    val totalXp: Int,
    val totalCoins: Int,
    val todayGameXp: Int,
    val dailyXpCap: Int = GameScoringPolicy.DAILY_GAME_XP_CAP,
    val syncedAt: Long
)

@Serializable
data class GameBestScoreSummaryDto(
    val gameType: String,
    val bestScore: Int,
    val gamesPlayed: Int
)

@Serializable
data class GameHistoryRecordDto(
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

@Serializable
data class GameHistoryResponseDto(
    val totalXp: Int,
    val totalCoins: Int,
    val todayGameXp: Int,
    val dailyXpCap: Int = GameScoringPolicy.DAILY_GAME_XP_CAP,
    val totalRounds: Int,
    val streakDays: Int,
    val statsByGame: List<GameBestScoreSummaryDto>,
    val records: List<GameHistoryRecordDto>
)
