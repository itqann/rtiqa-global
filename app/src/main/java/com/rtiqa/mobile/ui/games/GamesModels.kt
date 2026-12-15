package com.rtiqa.mobile.ui.games

enum class GameType {
    MATH_SPEED,
    MEMORY_MATRIX,
    LOGIC_PUZZLE,
    WORD_VOCAB,
    SCIENCE_TRIVIA
}

enum class GameDifficulty(val displayNameAr: String, val displayNameEn: String, val xpMultiplier: Float) {
    EASY("سهل", "Easy", 1.0f),
    MEDIUM("متوسط", "Medium", 1.5f),
    HARD("صعب", "Hard", 2.0f),
    EXPERT("خبير", "Expert", 3.0f)
}

data class GameScoreRecord(
    val gameType: GameType,
    val difficulty: GameDifficulty,
    val score: Int,
    val xpEarned: Int,
    val timestamp: Long = System.currentTimeMillis()
)
