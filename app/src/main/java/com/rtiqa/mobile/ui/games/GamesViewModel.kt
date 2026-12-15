package com.rtiqa.mobile.ui.games

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class GamesUiState(
    val selectedDifficulty: GameDifficulty = GameDifficulty.MEDIUM,
    val totalXpEarnedToday: Int = 350,
    val completedGamesCount: Int = 4,
    val recentScores: List<GameScoreRecord> = emptyList(),
    val performanceProfile: LearnerPerformanceProfile = AdaptiveGameEngine.analyzePerformance(emptyList())
)

class GamesViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(GamesUiState())
    val uiState: StateFlow<GamesUiState> = _uiState.asStateFlow()

    fun setDifficulty(difficulty: GameDifficulty) {
        _uiState.update { it.copy(selectedDifficulty = difficulty) }
    }

    fun recordGameCompletion(gameType: GameType, score: Int, xpEarned: Int) {
        val record = GameScoreRecord(
            gameType = gameType,
            difficulty = _uiState.value.selectedDifficulty,
            score = score,
            xpEarned = xpEarned
        )
        _uiState.update { current ->
            val updatedScores = listOf(record) + current.recentScores.take(9)
            current.copy(
                totalXpEarnedToday = current.totalXpEarnedToday + xpEarned,
                completedGamesCount = current.completedGamesCount + 1,
                recentScores = updatedScores,
                performanceProfile = AdaptiveGameEngine.analyzePerformance(updatedScores)
            )
        }
    }
}
