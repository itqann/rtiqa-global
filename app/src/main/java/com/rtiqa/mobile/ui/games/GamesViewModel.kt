package com.rtiqa.mobile.ui.games

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.remote.NetworkMonitor
import com.rtiqa.mobile.data.repository.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class GamesUiState(
    val selectedDifficulty: GameDifficulty = GameDifficulty.MEDIUM,
    val selectedAgeGroup: AgeGroup = AgeGroup.JUNIORS,
    val totalXpEarnedToday: Int = 0,
    val completedGamesCount: Int = 0,
    val gameStreakDays: Int = 0,
    val statsByGame: Map<GameType, GameDomainStats> = emptyMap(),
    val recentScores: List<GameScoreRecord> = emptyList(),
    val performanceProfile: LearnerPerformanceProfile = AdaptiveGameEngine.analyzePerformance(emptyList()),
    val pendingSyncCount: Int = 0,
    val isAuthenticated: Boolean = false,
    val lastSubmissionResult: GameSubmissionResult? = null,
    val isSyncing: Boolean = false,
    val lastSyncFailed: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class GamesViewModel(application: Application) : AndroidViewModel(application) {
    private val diContainer = AppDiContainer.getInstance(application)
    private val database = RtiqaDatabase.getDatabase(application)
    private val appUserRepository = UserRepository(
        userProfileDao = database.userProfileDao(),
        authDataSource = diContainer.authRemoteDataSource,
        syncDataSource = diContainer.remoteSyncDataSource
    )
    private val progressRepository = GameProgressRepository(
        gameRecordDao = database.gameRecordDao(),
        offlineSyncManager = diContainer.offlineSyncManager,
        apiService = diContainer.apiService
    )
    private val networkMonitor = NetworkMonitor(application)

    private val submitMutex = Mutex()
    private val cloudSyncMutex = Mutex()
    private val _selectedDifficulty = MutableStateFlow(GameDifficulty.MEDIUM)
    private val _lastSubmissionResult = MutableStateFlow<GameSubmissionResult?>(null)
    private val _isSyncing = MutableStateFlow(false)
    private val _lastSyncFailed = MutableStateFlow(false)

    private val activeOwnerFlow = diContainer.authRepository.observeUserSession()

    val mathDraftStore = MathRoundDraftStore(database.mathRoundDraftDao())
    // Null means the initial session lookup has not completed, not an anonymous player.
    val mathOwnerKey: StateFlow<String?> = activeOwnerFlow.map {
        diContainer.authRepository.getCurrentUserId()?.takeIf { id -> id.isNotBlank() } ?: GUEST_OWNER_ID
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The displayed checkpoint owner, not whichever account happens to be active later. */
    suspend fun submitMathRound(expectedOwner: String, submission: GameRoundSubmission): GameSubmissionResult {
        require(submission.gameType == GameType.MATH_SPEED)
        val result = submitMutex.withLock {
            val activeOwner = diContainer.authRepository.getCurrentUserId()?.takeIf { it.isNotBlank() } ?: GUEST_OWNER_ID
            check(activeOwner == expectedOwner) { "Math round owner changed" }
            val saved = progressRepository.submitCompletedRound(expectedOwner, expectedOwner != GUEST_OWNER_ID, submission)
            val currentOwner = diContainer.authRepository.getCurrentUserId()?.takeIf { it.isNotBlank() } ?: GUEST_OWNER_ID
            check(currentOwner == expectedOwner) { "Math round owner changed" }
            _lastSubmissionResult.value = saved
            saved
        }
        // Guest results stay in the guest's local game history. Only the server can
        // credit the signed-in account, including a resumed or replayed round.
        if (expectedOwner != GUEST_OWNER_ID && result.record.syncStatus != GameSyncStatus.SYNCED) {
            viewModelScope.launch(Dispatchers.IO) { syncWithCloudInternal(expectedOwner) }
        }
        return result
    }

    init {
        diContainer.offlineSyncManager.setGameSyncReconciler { syncedOwnerId, response ->
            if (diContainer.authRepository.getCurrentUserId() == syncedOwnerId) {
                progressRepository.reconcileServerSyncBatch(syncedOwnerId, response)
                reconcileProfileTotals(syncedOwnerId, response.totalXp, response.totalCoins)
            }
        }

        viewModelScope.launch {
            activeOwnerFlow.collectLatest { session ->
                val userId = session?.id?.takeIf { it.isNotBlank() }
                if (userId != null) {
                    syncWithCloudInternal(userId)
                } else {
                    _isSyncing.value = false
                    _lastSyncFailed.value = false
                }
            }
        }

        viewModelScope.launch {
            networkMonitor.isOnline
                .distinctUntilChanged()
                .filter { it }
                .collect {
                    val userId = diContainer.authRepository.getCurrentUserId()
                    if (!userId.isNullOrBlank()) {
                        syncWithCloudInternal(userId)
                    }
                }
        }
    }

    private val coreStatsFlow = activeOwnerFlow.flatMapLatest { session ->
        val ownerKey = session?.id?.takeIf { it.isNotBlank() } ?: GUEST_OWNER_ID
        val isAuth = session != null
        combine(
            progressRepository.observeTodayXp(ownerKey),
            progressRepository.observeTotalCompletedCount(ownerKey),
            progressRepository.observeStreakDays(ownerKey),
            progressRepository.observeStatsByGame(ownerKey),
            progressRepository.observeRecentRecords(ownerKey, limit = 25),
            progressRepository.observePendingSyncCount(ownerKey)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            OwnerGameSnapshot(
                ownerKey = ownerKey,
                isAuthenticated = isAuth,
                todayXp = values[0] as Int,
                completedCount = values[1] as Int,
                streakDays = values[2] as Int,
                statsByGame = values[3] as Map<GameType, GameDomainStats>,
                recentRecords = values[4] as List<GameScoreRecord>,
                pendingSyncCount = values[5] as Int
            )
        }
    }

    val uiState: StateFlow<GamesUiState> = combine(
        coreStatsFlow,
        diContainer.preferencesDataStore.userPreferencesFlow,
        _selectedDifficulty,
        _lastSubmissionResult,
        _isSyncing,
        _lastSyncFailed
    ) { values ->
        val snapshot = values[0] as OwnerGameSnapshot
        val prefs = values[1] as com.rtiqa.core.data.datastore.UserPreferences
        val difficulty = values[2] as GameDifficulty
        val lastResult = values[3] as GameSubmissionResult?
        val isSyncing = values[4] as Boolean
        val lastSyncFailed = values[5] as Boolean
        val ageGroup = AgeGroup.fromCode(prefs.gameAgeGroup)
        GamesUiState(
            selectedDifficulty = difficulty,
            selectedAgeGroup = ageGroup,
            totalXpEarnedToday = snapshot.todayXp,
            completedGamesCount = snapshot.completedCount,
            gameStreakDays = snapshot.streakDays,
            statsByGame = snapshot.statsByGame,
            recentScores = snapshot.recentRecords,
            performanceProfile = AdaptiveGameEngine.analyzePerformance(
                recentScores = snapshot.recentRecords,
                statsByGame = snapshot.statsByGame
            ),
            pendingSyncCount = snapshot.pendingSyncCount,
            isAuthenticated = snapshot.isAuthenticated,
            lastSubmissionResult = lastResult,
            isSyncing = isSyncing,
            lastSyncFailed = lastSyncFailed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GamesUiState()
    )

    fun setDifficulty(difficulty: GameDifficulty) {
        _selectedDifficulty.value = difficulty
    }

    fun setAgeGroup(ageGroup: AgeGroup) {
        viewModelScope.launch {
            diContainer.preferencesDataStore.setGameAgeGroup(ageGroup.name)
        }
    }

    fun clearLastSubmissionResult() {
        _lastSubmissionResult.value = null
    }

    fun syncNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val userId = diContainer.authRepository.getCurrentUserId()
            if (!userId.isNullOrBlank()) {
                syncWithCloudInternal(userId)
            }
        }
    }

    private suspend fun syncWithCloudInternal(ownerUserId: String) {
        if (ownerUserId.isBlank()) return
        cloudSyncMutex.withLock {
            if (diContainer.authRepository.getCurrentUserId() != ownerUserId) return
            _isSyncing.value = true
            _lastSyncFailed.value = false
            try {
                val result = progressRepository.syncWithServer(
                    ownerUserId = ownerUserId,
                    isActiveOwnerStillValid = {
                        diContainer.authRepository.getCurrentUserId() == ownerUserId
                    }
                )
                when (result) {
                    is RtiqaResult.Success -> {
                        if (diContainer.authRepository.getCurrentUserId() == ownerUserId) {
                            val (serverXp, serverCoins) = result.data
                            reconcileProfileTotals(ownerUserId, serverXp, serverCoins)
                        }
                        _lastSyncFailed.value = false
                    }
                    is RtiqaResult.Error -> {
                        _lastSyncFailed.value = true
                    }
                    else -> Unit
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private suspend fun reconcileProfileTotals(ownerUserId: String, totalXp: Int, totalCoins: Int) {
        if (diContainer.authRepository.getCurrentUserId() != ownerUserId) return
        val coreDao = diContainer.database.userProfileDao()
        val existingCore = coreDao.getUserProfile().firstOrNull()
        if (existingCore != null && existingCore.id == ownerUserId) {
            coreDao.insertOrUpdateProfile(existingCore.copy(levelXp = totalXp.coerceAtLeast(0)))
        }
        appUserRepository.applyAuthoritativeRewards(ownerUserId, totalXp, totalCoins)
        // Refresh the visible math result from the same owner's persisted authoritative record.
        val previous = _lastSubmissionResult.value
        if (previous?.record?.gameType == GameType.MATH_SPEED) {
            val refreshed = progressRepository.observeRecentRecords(ownerUserId, limit = 25).firstOrNull()
                ?.firstOrNull { it.sessionId == previous.record.sessionId }
            if (refreshed != null && diContainer.authRepository.getCurrentUserId() == ownerUserId &&
                _lastSubmissionResult.value?.record?.sessionId == previous.record.sessionId) {
                _lastSubmissionResult.value = previous.copy(record = refreshed)
            }
        }
    }

    fun submitCompletedRound(
        submission: GameRoundSubmission,
        onRewardsEarned: (xpEarned: Int, coinsEarned: Int) -> Unit
    ) {
        viewModelScope.launch {
            var shouldTriggerCloudSync = false
            var syncOwnerId: String? = null
            submitMutex.withLock {
                val activeUserId = diContainer.authRepository.getCurrentUserId()
                val ownerKey = activeUserId?.takeIf { it.isNotBlank() } ?: GUEST_OWNER_ID
                val isAuth = !activeUserId.isNullOrBlank()

                val result = progressRepository.submitCompletedRound(
                    ownerUserId = ownerKey,
                    isAuthenticated = isAuth,
                    submission = submission
                )
                _lastSubmissionResult.value = result
                // Authenticated math rewards remain estimates until the existing server reconciliation.
                if (result.isNewlyRecorded && (result.record.xpEarned > 0 || result.record.coinsEarned > 0) &&
                    !(submission.gameType == GameType.MATH_SPEED && isAuth)) {
                    onRewardsEarned(result.record.xpEarned, result.record.coinsEarned)
                }
                if (result.isNewlyRecorded && isAuth) {
                    shouldTriggerCloudSync = true
                    syncOwnerId = ownerKey
                }
            }
            if (shouldTriggerCloudSync && !syncOwnerId.isNullOrBlank()) {
                launch(Dispatchers.IO) {
                    syncWithCloudInternal(syncOwnerId!!)
                }
            }
        }
    }

    private data class OwnerGameSnapshot(
        val ownerKey: String,
        val isAuthenticated: Boolean,
        val todayXp: Int,
        val completedCount: Int,
        val streakDays: Int,
        val statsByGame: Map<GameType, GameDomainStats>,
        val recentRecords: List<GameScoreRecord>,
        val pendingSyncCount: Int
    )

    companion object {
        const val GUEST_OWNER_ID = "guest"
    }
}
