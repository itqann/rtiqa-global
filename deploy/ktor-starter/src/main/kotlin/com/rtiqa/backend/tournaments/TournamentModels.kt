package com.rtiqa.backend.tournaments

import kotlinx.serialization.Serializable

@Serializable
data class TournamentDto(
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

@Serializable
data class TournamentQuestionDto(
    val id: String,
    val tournamentId: String,
    val questionIndex: Int,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val points: Int
)

@Serializable
data class TournamentRegisterResponseDto(
    val success: Boolean,
    val tournamentId: String,
    val participantStatus: String,
    val message: String
)

@Serializable
data class TournamentSubmitRequestDto(
    val answers: Map<String, Int> = emptyMap(),
    val timeTakenSeconds: Int = 0
)

@Serializable
data class TournamentSubmitResponseDto(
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

@Serializable
data class LeaderboardEntryDto(
    val rank: Int,
    val displayName: String,
    val isChildMasked: Boolean = false,
    val score: Int,
    val timeTakenSeconds: Int,
    val badgeId: String? = null,
    val isCurrentUser: Boolean = false
)

@Serializable
data class TournamentLeaderboardDto(
    val tournamentId: String,
    val titleAr: String,
    val titleEn: String,
    val totalParticipants: Int,
    val entries: List<LeaderboardEntryDto>,
    val currentUserEntry: LeaderboardEntryDto? = null
)

@Serializable
data class TournamentCertificateDto(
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
