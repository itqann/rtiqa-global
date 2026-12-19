package com.rtiqa.mobile.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.data.worker.OfflineSyncWorker
import com.rtiqa.core.database.entity.UserProfileEntity
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.remote.NetworkMonitor
import com.rtiqa.mobile.data.repository.UserRepository
import com.rtiqa.mobile.domain.model.Course
import com.rtiqa.mobile.domain.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.distinctUntilChanged

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val database = RtiqaDatabase.getDatabase(application)
    private val diContainer = AppDiContainer.getInstance(application)
    private val userRepository = UserRepository(
        userProfileDao = database.userProfileDao(),
        authDataSource = diContainer.authRemoteDataSource,
        syncDataSource = diContainer.remoteSyncDataSource
    )
    private val networkMonitor = NetworkMonitor(application)

    init {
        // Ensure RetrofitNetworkClient.activeApiService is initialized early for all consumers
        diContainer.apiService
        viewModelScope.launch {
            diContainer.authRepository.observeUserSession().map { it?.id }.distinctUntilChanged().collectLatest { userId ->
                if (userId != null) {
                    refreshRemoteProfile()
                } else {
                    diContainer.globalSyncMutex.withLock {
                        if (diContainer.authRepository.getCurrentUserId() == null) userRepository.clearAuthenticatedProfiles()
                    }
                }
            }
        }
    }

    val userProfile: StateFlow<UserProfile> = combine(
        diContainer.authRepository.observeUserSession(),
        diContainer.preferencesDataStore.userPreferencesFlow,
        userRepository.userProfile
    ) { sessionUser, prefs, localProfile ->
        if (sessionUser != null) {
            val matchedLocal = localProfile.takeIf { it.id == sessionUser.id }
            UserProfile(
                id = sessionUser.id,
                name = sessionUser.name,
                email = sessionUser.email,
                avatarResName = matchedLocal?.avatarResName ?: "img_ai_tutor_avatar_1785095337393",
                xp = sessionUser.levelXp,
                coins = matchedLocal?.coins ?: 0,
                level = (sessionUser.levelXp / 100).coerceAtLeast(1),
                streakDays = sessionUser.streakDays,
                currentGoal = matchedLocal?.currentGoal ?: "",
                language = prefs.language,
                isOfflineAutoSyncEnabled = prefs.isOfflineModeEnabled,
                isDarkMode = prefs.isDarkTheme,
                isAdmin = sessionUser.isAdmin
            )
        } else {
            val guestLocal = if (localProfile.id.isBlank()) localProfile else UserProfile()
            guestLocal.copy(
                language = prefs.language,
                isOfflineAutoSyncEnabled = prefs.isOfflineModeEnabled,
                isDarkMode = prefs.isDarkTheme
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserProfile(isDarkMode = false)
    )

    val coreCourses: StateFlow<List<Course>> = diContainer.courseRepository.getCourses()
        .map { coreList ->
            coreList.map { c ->
                Course(
                    id = c.id,
                    title = c.title,
                    titleAr = c.titleAr?.takeIf { it.isNotBlank() } ?: c.title,
                    category = c.category,
                    categoryAr = c.category,
                    description = c.description,
                    descriptionAr = c.descriptionAr?.takeIf { it.isNotBlank() } ?: c.description,
                    rating = c.rating,
                    durationMinutes = c.durationMinutes,
                    totalLessons = c.totalLessons,
                    enrolledCount = 0,
                    imageResName = "img_course_ai_1785095326156",
                    level = c.level,
                    tags = emptyList(),
                    progressPercent = c.normalizedProgress(),
                    isBookmarked = c.isBookmarked,
                    isDownloaded = c.isDownloaded,
                    isEnrolled = c.isEnrolled
                )
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = true
    )

    private val _currentScreenRoute = MutableStateFlow("home")
    val currentScreenRoute: StateFlow<String> = _currentScreenRoute.asStateFlow()

    fun refreshRemoteProfile() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val activeId = diContainer.authRepository.getCurrentUserId() ?: return@launch
                val sid = diContainer.restSessionStore.getSessionId() ?: return@launch
                val response = diContainer.apiService.getUserProfile()
                if (response.isSuccessful) {
                    val netUser = response.body() ?: return@launch
                    if (netUser.id != activeId) return@launch
                    diContainer.globalSyncMutex.withLock {
                        if (sid != diContainer.restSessionStore.getSessionId() ||
                            activeId != diContainer.authRepository.getCurrentUserId()) return@withLock
                        val existing = diContainer.database.userProfileDao().getUserProfile().firstOrNull()?.takeIf { it.id == activeId }
                        diContainer.database.userProfileDao().insertOrUpdateProfile(
                            UserProfileEntity(
                                id = netUser.id,
                                name = netUser.name,
                                email = netUser.email,
                                avatarUrl = existing?.avatarUrl,
                                levelXp = netUser.totalXp,
                                streakDays = netUser.streakCount,
                                isAdmin = existing?.isAdmin ?: false,
                                isOfflineModeEnabled = existing?.isOfflineModeEnabled ?: false,
                                schoolId = existing?.schoolId
                            )
                        )
                        userRepository.syncAuthoritativeProfile(
                            userId = netUser.id,
                            name = netUser.name,
                            email = netUser.email,
                            totalXp = netUser.totalXp,
                            totalCoins = netUser.coins,
                            streakDays = netUser.streakCount
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep cached Room profile when offline
            }
        }
    }

    fun navigateTo(route: String) {
        _currentScreenRoute.value = route
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val current = userProfile.value.language
            val newLang = if (current == "ar") "en" else "ar"
            diContainer.preferencesDataStore.setLanguage(newLang)
            userRepository.updateLanguage(newLang)
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            val newDark = !userProfile.value.isDarkMode
            diContainer.preferencesDataStore.setDarkTheme(newDark)
            userRepository.updateTheme(newDark)
        }
    }

    fun toggleOfflineAutoSync() {
        viewModelScope.launch {
            val newEnabled = !userProfile.value.isOfflineAutoSyncEnabled
            diContainer.preferencesDataStore.setOfflineMode(newEnabled)
            userRepository.updateOfflineAutoSync(newEnabled)
            if (newEnabled) {
                val appContext = getApplication<Application>()
                OfflineSyncWorker.schedulePeriodicSync(appContext)
                OfflineSyncWorker.triggerImmediateSync(appContext)
            }
        }
    }

    fun addRewards(xp: Int, coins: Int) {
        viewModelScope.launch {
            if (diContainer.authRepository.getCurrentUserId() != null && xp > 0) {
                diContainer.userRepository.addXp(xp)
            }
            userRepository.addRewards(xp, coins)
        }
    }

    /**
     * Updates local profile counters optimistically right after a game round is saved offline;
     * authoritative server totals replace these values as soon as game sync completes.
     */
    fun addGameOptimisticRewards(xp: Int, coins: Int) {
        if (xp <= 0 && coins <= 0) return
        viewModelScope.launch {
            val activeId = diContainer.authRepository.getCurrentUserId()
            diContainer.globalSyncMutex.withLock {
                if (activeId != diContainer.authRepository.getCurrentUserId()) return@withLock
                if (activeId != null && xp > 0) {
                    val existing = diContainer.database.userProfileDao().getUserProfile().firstOrNull()
                    if (existing != null && existing.id == activeId) {
                        diContainer.database.userProfileDao().insertOrUpdateProfile(
                            existing.copy(levelXp = existing.levelXp + xp)
                        )
                    }
                }
                userRepository.addRewards(xp, coins)
            }
        }
    }
}
