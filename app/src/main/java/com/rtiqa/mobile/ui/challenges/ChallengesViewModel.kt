package com.rtiqa.mobile.ui.challenges

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Calendar

data class ChallengesUiState(
    val challenges: List<ChallengeItem> = listOf(
        ChallengeItem(
            id = "c_daily_math",
            titleAr = "تحدي سرعة الرياضيات",
            titleEn = "Math Speed Challenge",
            descriptionAr = "أكمل جولة واحدة في لعبة سرعة الرياضيات",
            descriptionEn = "Complete 1 round in Math Speed game",
            frequency = ChallengeFrequency.DAILY,
            category = ChallengeCategory.GAME_MATH,
            targetCount = 1,
            currentProgress = 0,
            rewardXp = 100,
            rewardCoins = 15,
            isCompleted = false,
            isRewardClaimed = false,
            resetTimestamp = System.currentTimeMillis() + 86400000L
        ),
        ChallengeItem(
            id = "c_daily_lesson",
            titleAr = "قارئ المعرفة اليومي",
            titleEn = "Daily Knowledge Reader",
            descriptionAr = "أكمل درساً تعليمياً واحداً في أي مقرر",
            descriptionEn = "Complete 1 educational lesson in any course",
            frequency = ChallengeFrequency.DAILY,
            category = ChallengeCategory.LESSON,
            targetCount = 1,
            currentProgress = 1,
            rewardXp = 120,
            rewardCoins = 20,
            isCompleted = true,
            isRewardClaimed = false,
            resetTimestamp = System.currentTimeMillis() + 86400000L
        ),
        ChallengeItem(
            id = "c_weekly_quiz",
            titleAr = "خبير التقييمات الأسبوعي",
            titleEn = "Weekly Quiz Expert",
            descriptionAr = "اجتز 3 تقييمات تفاعلية بنجاح",
            descriptionEn = "Pass 3 interactive quizzes successfully",
            frequency = ChallengeFrequency.WEEKLY,
            category = ChallengeCategory.QUIZ,
            targetCount = 3,
            currentProgress = 2,
            rewardXp = 400,
            rewardCoins = 50,
            isCompleted = false,
            isRewardClaimed = false,
            resetTimestamp = System.currentTimeMillis() + 604800000L
        )
    ),
    val skills: List<SkillNode> = listOf(
        SkillNode("s_math", "الرياضيات والتفكير الرقمي", "Mathematics & Numbers", 3, 450, 600, "Calculate"),
        SkillNode("s_logic", "المنطق والاستدلال", "Logic & Reasoning", 2, 280, 500, "Extension"),
        SkillNode("s_ai", "الذكاء الاصطناعي والتقنية", "AI & Technology", 4, 720, 1000, "AutoAwesome"),
        SkillNode("s_memory", "التركيز والذاكرة", "Memory & Focus", 3, 390, 600, "Psychology")
    ),
    val personalGoals: List<PersonalGoal> = listOf(
        PersonalGoal("g_daily", "التطور المستمر (15 دقيقة يومياً)", "Continuous Growth (15m daily)", 7, 5, true),
        PersonalGoal("g_master", "إتقان 5 مهارات أساسية", "Master 5 Core Skills", 5, 3, true)
    )
)

class ChallengesViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(ChallengesUiState())
    val uiState: StateFlow<ChallengesUiState> = _uiState.asStateFlow()

    fun claimChallengeReward(challengeId: String, onRewardGranted: (Int, Int) -> Unit) {
        _uiState.update { state ->
            val updatedList = state.challenges.map { c ->
                if (c.id == challengeId && c.isCompleted && !c.isRewardClaimed) {
                    onRewardGranted(c.rewardXp, c.rewardCoins)
                    c.copy(isRewardClaimed = true)
                } else {
                    c
                }
            }
            state.copy(challenges = updatedList)
        }
    }

    fun incrementProgress(category: ChallengeCategory) {
        _uiState.update { state ->
            val updatedList = state.challenges.map { c ->
                if (c.category == category && !c.isCompleted) {
                    val newProgress = (c.currentProgress + 1).coerceAtMost(c.targetCount)
                    val completed = newProgress >= c.targetCount
                    c.copy(currentProgress = newProgress, isCompleted = completed)
                } else {
                    c
                }
            }
            state.copy(challenges = updatedList)
        }
    }
}
