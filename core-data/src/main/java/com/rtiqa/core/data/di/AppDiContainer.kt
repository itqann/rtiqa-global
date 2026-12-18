package com.rtiqa.core.data.di

import android.content.Context
import com.rtiqa.core.ai.GeminiAiRepositoryImpl
import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.data.sync.KtorRemoteSyncDataSource

import com.rtiqa.core.data.remote.NodeAuthDataSourceImpl
import com.rtiqa.core.network.RestNetworkClient
import com.rtiqa.core.network.session.RestSessionStoreImpl
import com.rtiqa.core.network.session.RestSessionStore
import com.rtiqa.core.data.datasource.AcademicClassRemoteDataSource
import com.rtiqa.core.data.datasource.GradebookRemoteDataSource
import com.rtiqa.core.data.repository.AcademicClassRepositoryImpl
import com.rtiqa.core.data.repository.AuthRepositoryImpl
import com.rtiqa.core.data.repository.CourseRepositoryImpl
import com.rtiqa.core.data.repository.DownloadManagerImpl
import com.rtiqa.core.data.repository.GradebookRepositoryImpl
import com.rtiqa.core.data.repository.PermissionManagerImpl
import com.rtiqa.core.data.repository.QuizRepositoryImpl
import com.rtiqa.core.data.repository.UserRepositoryImpl
import com.rtiqa.core.data.sync.OfflineSyncManager
import com.rtiqa.core.data.sync.GameSyncReconciler
import com.rtiqa.core.database.RtiqaDatabase
import com.rtiqa.core.di.RtiqaCoreDiContainer
import com.rtiqa.core.domain.di.DomainUseCasesContainer
import com.rtiqa.core.domain.repository.AcademicClassRepository
import com.rtiqa.core.domain.repository.AiRepositoryContract
import com.rtiqa.core.domain.repository.AuthRemoteDataSource
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.repository.CourseRepositoryContract
import com.rtiqa.core.domain.repository.DownloadManagerContract
import com.rtiqa.core.domain.repository.GradebookRepository
import com.rtiqa.core.domain.repository.OfflineSyncContract
import com.rtiqa.core.domain.repository.PermissionContract
import com.rtiqa.core.domain.repository.QuizRepositoryContract
import com.rtiqa.core.domain.repository.RemoteSyncDataSource
import com.rtiqa.core.domain.repository.UserRepositoryContract
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.monitor.ConnectivityManagerNetworkMonitor
import com.rtiqa.core.network.monitor.NetworkMonitor
import com.rtiqa.core.ui.navigation.AppNavigator

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.rtiqa.core.database.entity.AiInsightEntity
import com.rtiqa.core.domain.model.AiInsight
import com.rtiqa.core.network.api.NetworkAiGenerateRequest

/**
 * Root Application DI Container providing dependency graph binding across all core and feature modules.
 */
class AppDiContainer(val context: Context) {

    companion object {
        const val REST_AUTH_ENABLED = true
        private val sharedSyncMutex = Mutex()

        @Volatile
        private var INSTANCE: AppDiContainer? = null

        fun getInstance(context: Context): AppDiContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppDiContainer(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    val globalSyncMutex: Mutex get() = sharedSyncMutex
    val coreDiContainer: RtiqaCoreDiContainer by lazy {
        RtiqaCoreDiContainer(context)
    }
    
    val database: RtiqaDatabase by lazy {
        RtiqaDatabase.getInstance(context)
    }
    
    val preferencesDataStore: RtiqaPreferencesDataStore by lazy {
        RtiqaPreferencesDataStore(context)
    }

    val restSessionStore: RestSessionStoreImpl by lazy {
        RestSessionStoreImpl(coreDiContainer.securityManager)
    }

    val okHttpClient by lazy {
        RetrofitNetworkClient.createOkHttpClient(
            sessionStore = restSessionStore,
            securityManager = coreDiContainer.securityManager,
            isDebug = false
        )
    }

    val apiService: RtiqaApiService by lazy {
        RetrofitNetworkClient.createApiService(okHttpClient)
    }

    val networkMonitor: NetworkMonitor by lazy {
        ConnectivityManagerNetworkMonitor(context)
    }


    val restNetworkClient: RestNetworkClient by lazy {
        RestNetworkClient(restSessionStore, isDebug = false)
    }

    val authRemoteDataSource: AuthRemoteDataSource by lazy {
        NodeAuthDataSourceImpl(authRepository)
    }

    val remoteSyncDataSource: RemoteSyncDataSource by lazy {
        KtorRemoteSyncDataSource(apiService)
    }

    val offlineSyncManager: OfflineSyncManager by lazy {
        OfflineSyncManager(
            apiService = apiService,
            courseDao = database.courseDao(),
            syncDao = database.syncDao(),
            syncMutex = globalSyncMutex,
            sessionStore = restSessionStore,
            securityManager = coreDiContainer.securityManager,
            preferences = preferencesDataStore,
            scheduleUpload = {
                com.rtiqa.core.data.worker.OfflineSyncWorker.triggerImmediateSync(context.applicationContext)
            },
            userProfileDao = database.userProfileDao()
        ).also { manager ->
            // WorkManager may run in a new process before any game screen has opened.
            manager.setGameSyncReconciler(context.applicationContext as? GameSyncReconciler)
        }
    }

    val offlineSyncContract: OfflineSyncContract by lazy {
        offlineSyncManager
    }

    suspend fun expireSession(id: String): Boolean = authRepository.expireSession(id)

    val authRepository: AuthRepositoryImpl by lazy {
        AuthRepositoryImpl(
            identity = RetrofitNetworkClient.identity(okHttpClient),
            google = RetrofitNetworkClient.googleIdentity(okHttpClient),
            clearGoogleCredentialState = {
                kotlinx.coroutines.withTimeoutOrNull(3000L) {
                    androidx.credentials.CredentialManager.create(context.applicationContext)
                        .clearCredentialState(androidx.credentials.ClearCredentialStateRequest())
                }
                Unit
            },
            database = database,
            apiService = apiService,
            userProfileDao = database.userProfileDao(),
            preferencesDataStore = preferencesDataStore,
            securityManager = coreDiContainer.securityManager,
            sessionStore = restSessionStore,
            syncMutex = globalSyncMutex
        )
    }

    val downloadManager: DownloadManagerContract by lazy {
        DownloadManagerImpl(
            courseDao = database.courseDao()
        )
    }

    val permissionManager: PermissionContract by lazy {
        PermissionManagerImpl(
            context = context
        )
    }

    val courseRepository: CourseRepositoryContract by lazy {
        CourseRepositoryImpl(
            courseDao = database.courseDao(),
            lessonDao = database.lessonDao(),
            apiService = apiService,
            remoteSyncDataSource = remoteSyncDataSource,
            currentUserIdProvider = { authRepository.getCurrentUserId() },
            offlineSyncManager = offlineSyncManager
        )
    }

    val userRepository: UserRepositoryContract by lazy {
        UserRepositoryImpl(
            currentUserId = authRepository::getCurrentUserId,
            syncMutex = globalSyncMutex,
            userProfileDao = database.userProfileDao(),
            remoteSyncDataSource = remoteSyncDataSource
        )
    }

    val quizRepository: QuizRepositoryContract by lazy {
        QuizRepositoryImpl(
            academicDao = database.academicDao(),
            offlineSyncManager = offlineSyncManager,
            remoteSyncDataSource = remoteSyncDataSource,
            currentUserIdProvider = { authRepository.getCurrentUserId() }
        )
    }

    val aiRepository: AiRepositoryContract by lazy {
        val dao = database.aiInsightDao()
        GeminiAiRepositoryImpl(dao) { prompt ->
            val session = checkNotNull(restSessionStore.getSessionId())
            val org = checkNotNull(restSessionStore.getActiveOrganizationId())
            check(restSessionStore.getSessionToken() != null)
            val arabic = context.resources.configuration.locales[0].language == "ar"
            val response = apiService.generateAiGuidance(NetworkAiGenerateRequest(prompt, arabic))
            check(response.isSuccessful)
            val body = checkNotNull(response.body())
            check(body.isServerProcessed && body.text.isNotBlank() && body.model.isNotBlank())
            globalSyncMutex.withLock {
                check(session == restSessionStore.getSessionId() && org == restSessionStore.getActiveOrganizationId()
                    && restSessionStore.getSessionToken() != null)
                val id = java.util.UUID.randomUUID().toString()
                val time = System.currentTimeMillis()
                dao.insertInsight(AiInsightEntity(id = id, prompt = prompt, response = body.text,
                    timestamp = time, modelVersion = body.model))
                AiInsight(id = id, prompt = prompt, response = body.text, timestamp = time, modelVersion = body.model)
            }
        }
    }

    val gradebookRemoteDataSource: GradebookRemoteDataSource by lazy {
        GradebookRemoteDataSource(apiService)
    }

    val gradebookRepository: GradebookRepository by lazy {
        GradebookRepositoryImpl(gradebookRemoteDataSource)
    }

    val academicClassRemoteDataSource: AcademicClassRemoteDataSource by lazy {
        AcademicClassRemoteDataSource(apiService)
    }

    val academicClassRepository: AcademicClassRepository by lazy {
        AcademicClassRepositoryImpl(academicClassRemoteDataSource)
    }

    val domainUseCasesContainer: DomainUseCasesContainer by lazy {
        DomainUseCasesContainer(
            authRepository = authRepository,
            courseRepository = courseRepository,
            quizRepository = quizRepository,
            userRepository = userRepository,
            aiRepository = aiRepository,
            offlineSync = offlineSyncContract,
            downloadManager = downloadManager,
            gradebookRepository = gradebookRepository,
            academicClassRepository = academicClassRepository
        )
    }

    val appNavigator: AppNavigator by lazy {
        AppNavigator()
    }
}
