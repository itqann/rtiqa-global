package com.rtiqa.mobile.ui.tournaments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.NetworkTournamentCertificateDto
import com.rtiqa.core.network.api.NetworkTournamentSubmitRequestDto
import com.rtiqa.core.network.api.NetworkTournamentSubmitResponseDto
import com.rtiqa.core.network.api.RtiqaApiService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TournamentsUiState(
    val isLoading: Boolean = false,
    val selectedScope: TournamentScope? = null,
    val selectedCategory: TournamentCategory? = null,
    val tournaments: List<TournamentItem> = emptyList(),
    val activeTournament: TournamentItem? = null,
    val questions: List<TournamentQuestion> = emptyList(),
    val currentQuestionIndex: Int = 0,
    val selectedAnswers: Map<String, Int> = emptyMap(),
    val timeRemainingSeconds: Int = 900,
    val isSubmitting: Boolean = false,
    val submissionResult: NetworkTournamentSubmitResponseDto? = null,
    val leaderboard: List<LeaderboardItem> = emptyList(),
    val activeCertificate: NetworkTournamentCertificateDto? = null,
    val stages: List<TournamentStageItem> = emptyList(),
    val errorMessage: String? = null
)

class TournamentsViewModel(
    private val apiService: RtiqaApiService? = RetrofitNetworkClient.activeApiService
) : ViewModel() {

    private val _uiState = MutableStateFlow(TournamentsUiState())
    val uiState: StateFlow<TournamentsUiState> = _uiState.asStateFlow()

    init {
        loadTournaments()
    }

    fun loadTournaments() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val response = service.getTournaments(
                        scope = _uiState.value.selectedScope?.name,
                        category = _uiState.value.selectedCategory?.name
                    )
                    if (response.isSuccessful && response.body() != null) {
                        val items = response.body()!!.map { dto ->
                            TournamentItem(
                                id = dto.id,
                                slug = dto.slug,
                                titleAr = dto.titleAr,
                                titleEn = dto.titleEn,
                                descriptionAr = dto.descriptionAr,
                                descriptionEn = dto.descriptionEn,
                                scope = try { TournamentScope.valueOf(dto.scope) } catch (e: Exception) { TournamentScope.GLOBAL },
                                category = try { TournamentCategory.valueOf(dto.category) } catch (e: Exception) { TournamentCategory.MATH },
                                status = try { TournamentStatus.valueOf(dto.status) } catch (e: Exception) { TournamentStatus.ACTIVE },
                                durationMinutes = dto.durationMinutes,
                                totalQuestions = dto.totalQuestions,
                                rewardXp = dto.rewardXp,
                                rewardCoins = dto.rewardCoins,
                                badgeId = dto.badgeId,
                                isRegistered = dto.isRegistered,
                                userStatus = dto.userStatus,
                                userScore = dto.userScore,
                                userRank = dto.userRank
                            )
                        }
                        _uiState.update { it.copy(tournaments = items, isLoading = false) }
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(tournaments = emptyList(), isLoading = false, errorMessage = "REQUEST_FAILED") }
        }
    }

    fun setScopeFilter(scope: TournamentScope?) {
        _uiState.update { it.copy(selectedScope = scope) }
        loadTournaments()
    }

    fun setCategoryFilter(category: TournamentCategory?) {
        _uiState.update { it.copy(selectedCategory = category) }
        loadTournaments()
    }

    fun selectTournament(tournament: TournamentItem) {
        _uiState.update {
            it.copy(
                activeTournament = tournament,
                timeRemainingSeconds = tournament.durationMinutes * 60,
                selectedAnswers = emptyMap(),
                currentQuestionIndex = 0,
                submissionResult = null
            )
        }
        loadQuestions(tournament.id)
    }

    fun loadQuestions(tournamentId: String) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val response = service.getTournamentQuestions(tournamentId)
                    if (response.isSuccessful && response.body() != null) {
                        val qs = response.body()!!.map {
                            TournamentQuestion(
                                id = it.id,
                                tournamentId = it.tournamentId,
                                questionIndex = it.questionIndex,
                                promptAr = it.promptAr,
                                promptEn = it.promptEn,
                                optionsAr = it.optionsAr,
                                optionsEn = it.optionsEn,
                                points = it.points
                            )
                        }
                        _uiState.update { it.copy(questions = qs) }
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(questions = emptyList(), errorMessage = "REQUEST_FAILED") }
        }
    }

    fun registerForTournament(tournamentId: String, onRegistered: () -> Unit) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val response = service.registerForTournament(tournamentId)
                    if (response.isSuccessful && response.body()?.success == true) {
                        onRegistered()
                        loadTournaments()
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(isSubmitting = false, errorMessage = "REQUEST_FAILED") }
        }
    }

    fun selectOption(questionId: String, optionIndex: Int) {
        _uiState.update { current ->
            current.copy(selectedAnswers = current.selectedAnswers + (questionId to optionIndex))
        }
    }

    fun nextQuestion() {
        _uiState.update {
            val next = (it.currentQuestionIndex + 1).coerceAtMost(it.questions.size - 1)
            it.copy(currentQuestionIndex = next)
        }
    }

    fun prevQuestion() {
        _uiState.update {
            val prev = (it.currentQuestionIndex - 1).coerceAtLeast(0)
            it.copy(currentQuestionIndex = prev)
        }
    }

    fun submitTournament(
        timeTakenSeconds: Int,
        onSubmitted: (Int, Int, String?) -> Unit
    ) {
        val tournId = _uiState.value.activeTournament?.id ?: return
        _uiState.update { it.copy(isSubmitting = true) }

        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val req = NetworkTournamentSubmitRequestDto(
                        answers = _uiState.value.selectedAnswers,
                        timeTakenSeconds = timeTakenSeconds
                    )
                    val response = service.submitTournamentAnswers(tournId, req)
                    if (response.isSuccessful && response.body() != null) {
                        val body = response.body()!!
                        if (!body.success) {
                            _uiState.update { it.copy(isSubmitting = false, errorMessage = "REQUEST_FAILED") }
                            return@launch
                        }
                        _uiState.update {
                            it.copy(isSubmitting = false, submissionResult = body)
                        }
                        onSubmitted(body.xpEarned, body.coinsEarned, body.certificateId)
                        loadLeaderboard(tournId)
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(isSubmitting = false, submissionResult = null, errorMessage = "REQUEST_FAILED") }
        }
    }

    fun loadLeaderboard(tournamentId: String) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val response = service.getTournamentLeaderboard(tournamentId)
                    if (response.isSuccessful && response.body() != null) {
                        val entries = response.body()!!.entries.map {
                            LeaderboardItem(
                                rank = it.rank,
                                displayName = it.displayName,
                                isChildMasked = it.isChildMasked,
                                score = it.score,
                                timeTakenSeconds = it.timeTakenSeconds,
                                badgeId = it.badgeId,
                                isCurrentUser = it.isCurrentUser
                            )
                        }
                        _uiState.update { it.copy(leaderboard = entries) }
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(leaderboard = emptyList(), errorMessage = "REQUEST_FAILED") }
        }
    }

    fun loadCertificate(tournamentId: String) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val response = service.getTournamentCertificate(tournamentId)
                    if (response.isSuccessful && response.body() != null) {
                        _uiState.update { it.copy(activeCertificate = response.body()) }
                    }
                }
            } catch (e: Exception) {
                // Fallback
            }
        }
    }

    fun dismissCertificate() {
        _uiState.update { it.copy(activeCertificate = null) }
    }

    fun loadStages(tournamentId: String) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val res = service.getTournamentStages(tournamentId)
                    if (res.isSuccessful && res.body() != null) {
                        val items = res.body()!!.map {
                            TournamentStageItem(
                                id = it.id,
                                tournamentId = it.tournamentId,
                                stageName = it.stageName,
                                stageIndex = it.stageIndex,
                                startTime = it.startTime,
                                endTime = it.endTime,
                                passingScore = it.passingScore,
                                maxQualifiers = it.maxQualifiers,
                                isCurrent = it.isCurrent
                            )
                        }
                        _uiState.update { state -> state.copy(stages = items) }
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(stages = emptyList(), errorMessage = "REQUEST_FAILED") }
        }
    }

    fun registerTeam(tournamentId: String, teamName: String, onRegistered: () -> Unit) {
        viewModelScope.launch {
            try {
                val service = apiService
                if (service != null) {
                    val req = com.rtiqa.core.network.api.NetworkTeamRegistrationRequestDto(teamName = teamName)
                    val res = service.registerTeam(tournamentId, req)
                    if (res.isSuccessful && res.body()?.success == true) {
                        onRegistered()
                        loadTournaments()
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network errors and rejected operations share the same non-success state.
            }
            _uiState.update { it.copy(isSubmitting = false, errorMessage = "REQUEST_FAILED") }
        }
    }
}
