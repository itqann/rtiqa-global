package com.rtiqa.mobile.ui.games

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.rtiqa.core.data.datastore.dataStore
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.remote.NetworkMonitor
import com.rtiqa.mobile.data.repository.UserRepository
import com.rtiqa.mobile.ui.games.garden.GardenProgressStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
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
    val lastSyncFailed: Boolean = false,
    val ownerKey: String? = null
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
    private data class SavedRound(val owner: String, val result: GameSubmissionResult)
    private val _lastSubmissionResult = MutableStateFlow<SavedRound?>(null)
    // Server timestamps may place this session outside the hub's most recent 25 entries.
    private val visibleResult = _lastSubmissionResult.flatMapLatest { saved ->
        if (saved == null || saved.result.record.gameType !in setOf(GameType.MEMORY_MATRIX, GameType.MATH_SPEED)) {
            flowOf(saved)
        } else {
            progressRepository.observeRecord(saved.owner, saved.result.record.sessionId).map { record ->
                record?.let { saved.copy(result = saved.result.copy(record = it)) }
            }
        }
    }
    private val _isSyncing = MutableStateFlow(false)
    private val _lastSyncFailed = MutableStateFlow(false)

    private val activeOwnerFlow = diContainer.authRepository.observeUserSession()
        .map { it?.id?.takeIf(String::isNotBlank) }
        .distinctUntilChanged()

    internal val gardenProgress = GardenProgressStore(application.dataStore, viewModelScope)
    val mathDraftStore = MathRoundDraftStore(database.mathRoundDraftDao())
    // Null means the initial session lookup has not completed, not an anonymous player.
    val gameOwnerKey: StateFlow<String?> = activeOwnerFlow.map {
        it ?: GUEST_OWNER_ID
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
            _lastSubmissionResult.value = SavedRound(expectedOwner, saved)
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
        viewModelScope.launch {
            combine(activeOwnerFlow, networkMonitor.isOnline) { owner, online -> owner to online }
                .distinctUntilChanged()
                .collectLatest { (owner, online) ->
                    if (owner != null && online) {
                        syncWithCloudInternal(owner)
                    } else if (owner == null) {
                        _isSyncing.value = false
                        _lastSyncFailed.value = false
                    }
                }
        }
    }

    private val coreStatsFlow = activeOwnerFlow.flatMapLatest { userId ->
        val ownerKey = userId ?: GUEST_OWNER_ID
        val isAuth = userId != null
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
        visibleResult,
        _isSyncing,
        _lastSyncFailed
    ) { values ->
        val snapshot = values[0] as OwnerGameSnapshot
        val prefs = values[1] as com.rtiqa.core.data.datastore.UserPreferences
        val difficulty = values[2] as GameDifficulty
        val lastResult = values[3] as SavedRound?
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
            lastSubmissionResult = lastResult?.takeIf { it.owner == snapshot.ownerKey }?.result,
            isSyncing = isSyncing,
            lastSyncFailed = lastSyncFailed,
            ownerKey = snapshot.ownerKey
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
                            diContainer.globalSyncMutex.withLock {
                                reconcileProfileTotals(ownerUserId, serverXp, serverCoins)
                            }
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
                if (submission.expectedOwnerKey != null && submission.expectedOwnerKey != ownerKey) {
                    return@withLock
                }

                val memory = submission.gameType == GameType.MEMORY_MATRIX
                val result = try {
                    if (memory && !isAuth) {
                        // Save the guest round and credit its local balance exactly once, even on retry.
                        diContainer.globalSyncMutex.withLock {
                            check(diContainer.authRepository.getCurrentUserId().isNullOrBlank())
                            database.withTransaction {
                                val saved = progressRepository.submitCompletedRound(ownerKey, false, submission)
                                if (saved.isNewlyRecorded) {
                                    appUserRepository.addRewards(saved.record.xpEarned, saved.record.coinsEarned)
                                }
                                saved
                            }
                        }
                    } else progressRepository.submitCompletedRound(ownerKey, isAuth, submission)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (submission.gameType != GameType.MEMORY_MATRIX) throw e
                    com.rtiqa.core.logging.RtiqaLog.e("GamesViewModel", "Memory round save failed", e)
                    return@withLock
                }
                if (diContainer.authRepository.getCurrentUserId() != activeUserId) return@withLock
                _lastSubmissionResult.value = SavedRound(ownerKey, result)
                // Signed-in memory rewards are credited only by server reconciliation.
                if (result.isNewlyRecorded && !memory &&
                    (result.record.xpEarned > 0 || result.record.coinsEarned > 0)) {
                    onRewardsEarned(result.record.xpEarned, result.record.coinsEarned)
                }
                if (isAuth && (result.isNewlyRecorded ||
                    (memory && result.record.syncStatus != GameSyncStatus.SYNCED))) {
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
