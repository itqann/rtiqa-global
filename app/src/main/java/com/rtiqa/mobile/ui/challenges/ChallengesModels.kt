package com.rtiqa.mobile.ui.challenges

enum class ChallengeFrequency {
    DAILY,
    WEEKLY
}

enum class ChallengeCategory {
    LESSON,
    QUIZ,
    GAME_MATH,
    GAME_MEMORY,
    GAME_LOGIC
}

data class ChallengeItem(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val frequency: ChallengeFrequency,
    val category: ChallengeCategory,
    val targetCount: Int,
    val currentProgress: Int,
    val rewardXp: Int,
    val rewardCoins: Int,
    val isCompleted: Boolean,
    val isRewardClaimed: Boolean,
    val resetTimestamp: Long
)

data class SkillNode(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val currentLevel: Int,
    val currentXp: Int,
    val nextLevelXp: Int,
    val iconName: String
)

data class PersonalGoal(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val targetDays: Int,
    val currentDays: Int,
    val isActive: Boolean
)
