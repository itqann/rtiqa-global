package com.rtiqa.mobile.ui.games

enum class GameType(
    val titleAr: String,
    val titleEn: String,
    val domainAr: String,
    val domainEn: String
) {
    MATH_SPEED(
        titleAr = "سرعة الرياضيات والحساب",
        titleEn = "Math Speed & Arithmetic",
        domainAr = "الرياضيات والمرونة العددية",
        domainEn = "Math & Number Agility"
    ),
    MEMORY_MATRIX(
        titleAr = "ذاكرة المفاهيم والتركيز",
        titleEn = "Memory & Focus Matrix",
        domainAr = "الذاكرة العاملة والانتباه",
        domainEn = "Working Memory & Focus"
    ),
    LOGIC_PUZZLE(
        titleAr = "التسلسل المنطقي والألغاز",
        titleEn = "Logic Puzzles & Sequences",
        domainAr = "الاستدلال وحل المشكلات",
        domainEn = "Logic & Reasoning"
    ),
    WORD_VOCAB(
        titleAr = "تفكيك الكلمات والمصطلحات",
        titleEn = "STEM Vocab & Word Lab",
        domainAr = "المعجم العلمي واللغات",
        domainEn = "Scientific Vocab & Coding"
    ),
    SCIENCE_TRIVIA(
        titleAr = "مختبر العلوم والمعرفة",
        titleEn = "Science & Knowledge Lab",
        domainAr = "العلوم الطبيعية والفضاء",
        domainEn = "Science & Discovery"
    )
}

enum class GameDifficulty(
    val displayNameAr: String,
    val displayNameEn: String,
    val xpMultiplier: Float,
    val baseXpPerCorrect: Int
) {
    EASY("مبتدئ / سهل", "Easy", 1.0f, 12),
    MEDIUM("متوسط", "Medium", 1.4f, 15),
    HARD("متقدم / صعب", "Hard", 1.8f, 18),
    EXPERT("خبير", "Expert", 2.2f, 22)
}

enum class AgeGroup(
    val displayNameAr: String,
    val displayNameEn: String,
    val ageRangeLabel: String
) {
    KIDS("أطفال", "Kids", "6–10"),
    JUNIORS("ناشئون", "Juniors", "11–14"),
    TEENS_ADULTS("يافعون وبالغون", "Teens & Adults", "15+");

    companion object {
        fun fromCode(raw: String?): AgeGroup =
            entries.firstOrNull { it.name == raw } ?: JUNIORS
    }
}

enum class GameSyncStatus(val code: String) {
    LOCAL_ONLY("LOCAL_ONLY"),
    QUEUED_FOR_SYNC("QUEUED_FOR_SYNC"),
    QUEUED_PENDING_INSERT("QUEUED_PENDING_INSERT"),
    SYNCED("SYNCED");

    companion object {
        fun fromCode(raw: String): GameSyncStatus =
            entries.firstOrNull { it.code == raw } ?: LOCAL_ONLY
    }
}

data class GameItemTelemetry(
    val itemId: String = "",
    val selectedAnswer: String = "",
    val isCorrect: Boolean = false,
    val responseTimeMs: Long = 0L
)

data class GameRoundSubmission(
    val sessionId: String,
    val gameType: GameType,
    val difficulty: GameDifficulty,
    val ageGroup: AgeGroup,
    val correctCount: Int,
    val totalCount: Int,
    val mistakesCount: Int,
    val durationSeconds: Int,
    val comboPeak: Int,
    val isCompletedNormally: Boolean = true,
    val recordType: String = "VERIFIED_ACHIEVEMENT",
    val items: List<GameItemTelemetry> = emptyList(),
    // Local account boundary; never serialized in game sync payloads.
    val expectedOwnerKey: String? = null
)

data class GameScoreRecord(
    val sessionId: String = "",
    val gameType: GameType,
    val difficulty: GameDifficulty,
    val ageGroup: AgeGroup = AgeGroup.JUNIORS,
    val score: Int,
    val maxScore: Int = 1000,
    val correctCount: Int = 0,
    val totalCount: Int = 0,
    val accuracyPercent: Int = 0,
    val xpEarned: Int,
    val coinsEarned: Int = 0,
    val durationSeconds: Int = 0,
    val comboPeak: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val syncStatus: GameSyncStatus = GameSyncStatus.LOCAL_ONLY,
    val isVerified: Boolean = false,
    val recordType: String = "TRAINING",
    val mistakesCount: Int? = null
)

data class GameDomainStats(
    val bestScore: Int = 0,
    val gamesPlayed: Int = 0
)

data class GameSubmissionResult(
    val isNewlyRecorded: Boolean,
    val record: GameScoreRecord,
    val capReachedToday: Boolean,
    val diminishedRewardApplied: Boolean
)
