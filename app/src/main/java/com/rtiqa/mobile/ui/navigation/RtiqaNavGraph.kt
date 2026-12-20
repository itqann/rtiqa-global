package com.rtiqa.mobile.ui.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.interceptor.RestAuthInterceptor
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.rtiqa.core.data.di.AppDiContainer
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.rtiqa.mobile.ui.components.OfflineModeBanner
import com.rtiqa.mobile.ui.components.RtiqaBottomBar
import com.rtiqa.mobile.ui.screens.AiTutorScreen
import com.rtiqa.mobile.ui.screens.DownloadsScreen
import com.rtiqa.mobile.ui.screens.HomeScreen
import com.rtiqa.mobile.ui.screens.ProfileScreen
import com.rtiqa.mobile.ui.screens.QuizScreen
import com.rtiqa.mobile.ui.screens.SettingsScreen
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.CourseViewModel
import com.rtiqa.mobile.ui.viewmodel.MainViewModel
import com.rtiqa.mobile.ui.viewmodel.QuizViewModel
import com.rtiqa.feature.courses.CoursesListScreen
import com.rtiqa.feature.courses.CourseDetailScreen as FeatureCourseDetailScreen
import com.rtiqa.feature.courses.CoursesListViewModel
import com.rtiqa.feature.courses.CourseDetailViewModel
import com.rtiqa.feature.courses.CoursesListViewModelFactory
import com.rtiqa.feature.courses.CourseDetailViewModelFactory
import com.rtiqa.feature.auth.ForgotPasswordScreen
import com.rtiqa.feature.auth.LoginScreen
import com.rtiqa.feature.auth.LoginViewModel
import com.rtiqa.feature.auth.LoginViewModelFactory
import com.rtiqa.feature.auth.RegisterScreen
import com.rtiqa.feature.auth.RegisterViewModel
import com.rtiqa.feature.auth.RegisterViewModelFactory
import com.rtiqa.feature.auth.SplashScreen
import com.rtiqa.feature.auth.WelcomeScreen

import com.rtiqa.feature.admin.AdminDashboardViewModel
import com.rtiqa.feature.admin.AdminScreen
import com.rtiqa.feature.admin.classes.ClassesScreen
import com.rtiqa.feature.admin.classes.ClassesViewModel
import com.rtiqa.feature.admin.classes.ClassesViewModelFactory
import com.rtiqa.feature.admin.school.SchoolsScreen
import com.rtiqa.feature.admin.school.SchoolViewModel
import com.rtiqa.feature.admin.school.SchoolViewModelFactory
import com.rtiqa.feature.admin.users.UsersScreen
import com.rtiqa.feature.admin.users.UserManagementViewModel
import com.rtiqa.feature.admin.users.UserViewModelFactory
import com.rtiqa.feature.admin.teacher.TeacherDashboardScreen
import com.rtiqa.feature.admin.teacher.TeacherDashboardViewModel
import com.rtiqa.feature.admin.teacher.TeacherDashboardUiAction
import com.rtiqa.feature.admin.teacher.gradebook.AcademicGradebookScreen
import com.rtiqa.feature.admin.teacher.gradebook.AcademicGradebookViewModel
import com.rtiqa.feature.admin.teacher.gradebook.AcademicGradebookViewModelFactory
import com.rtiqa.feature.admin.teacher.gradebook.GradebookClassSelectorScreen
import com.rtiqa.feature.admin.teacher.gradebook.GradebookClassSelectorViewModel
import com.rtiqa.feature.admin.teacher.gradebook.GradebookClassSelectorViewModelFactory

@Composable
fun RtiqaApp(
    mainViewModel: MainViewModel = viewModel(),
    courseViewModel: CourseViewModel = viewModel(),
    aiTutorViewModel: AiTutorViewModel = viewModel(),
    quizViewModel: QuizViewModel = viewModel(),
    gamesViewModel: com.rtiqa.mobile.ui.games.GamesViewModel = viewModel(),
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val appDiContainer = remember(context) {
        AppDiContainer.getInstance(context.applicationContext).also { it.apiService }
    }
    val scope = rememberCoroutineScope()

    val auth = appDiContainer.authRepository
    val sessions = appDiContainer.restSessionStore
    val sessionFlow = remember(auth) { auth.observeUserSession() }
    val activeSession by sessionFlow.collectAsState(initial = null)
    val isOnline by mainViewModel.isOnline.collectAsState()
    val currentProfile by mainViewModel.userProfile.collectAsState()
    // Never render the preceding account while independent Room flows catch up.
    val userProfile = if (currentProfile.id == activeSession?.id ||
        (activeSession == null && currentProfile.id.isBlank())) currentProfile
        else com.rtiqa.mobile.domain.model.UserProfile(language = currentProfile.language)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var checked by remember { mutableStateOf(sessions.getSessionId() == null) }
    var locked by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    var returnToWelcome by remember { mutableStateOf(false) }
    val rejected by RestAuthInterceptor.expiredSession.collectAsState()
    fun resetStack(route: String) {
        // Bottom navigation can restore previously saved destinations even after popUpTo.
        listOf("home", "courses", "ai_tutor", "quiz", "downloads", "profile").forEach {
            navController.clearBackStack(it)
        }
        navController.navigate(route) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
    fun signOut(everywhere: Boolean) {
        if (leaving) return
        leaving = true
        scope.launch {
            try {
                val result = auth.endSession(everywhere)
                if (result !is RtiqaResult.Success) {
                    val text = if (currentProfile.language == "ar")
                        "تم الخروج محليًا فقط. تعذّر تأكيد إنهاء الجلسات على الخادم."
                    else "Signed out locally. Could not confirm server sign-out."
                    android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
                }
                resetStack("welcome")
            } finally { leaving = false }
        }
    }
    LaunchedEffect(lifecycle, isOnline, rejected, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var validate = true
            while (true) {
                val id = sessions.getSessionId()
                if (!leaving && id != null) {
                    val usable = auth.maintainSession(validate)
                    locked = !usable && sessions.getSessionId() == id
                    if (!usable && !locked && !leaving && sessions.getSessionId() == null) {
                        returnToWelcome = true
                    }
                    validate = !usable
                } else if (id == null) {
                    locked = false
                }
                checked = true
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
    if (!checked) {
        androidx.compose.material3.CircularProgressIndicator()
        return
    }
    if (locked) {
        val arabic = currentProfile.language == "ar"
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            title = { androidx.compose.material3.Text(if (arabic) "تعذّر تجديد الجلسة" else "Unable to renew session") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { retry++ }) {
                androidx.compose.material3.Text(if (arabic) "إعادة المحاولة" else "Try again")
            } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = {
                scope.launch {
                    sessions.getSessionId()?.let { auth.expireSession(it) }
                    returnToWelcome = true
                    locked = false
                    retry++
                }
            }) { androidx.compose.material3.Text(if (arabic) "خروج محلي" else "Sign out locally") } }
        )
        return
    }
    LaunchedEffect(returnToWelcome) {
        if (returnToWelcome && sessions.getSessionId() == null) resetStack("welcome")
        returnToWelcome = false
    }
    val coreCourses by mainViewModel.coreCourses.collectAsState()

    val courses by courseViewModel.filteredCourses.collectAsState()
    val bookmarkedCourses by courseViewModel.bookmarkedCourses.collectAsState()
    val downloadedCourses by courseViewModel.downloadedCourses.collectAsState()
    val downloadedLessons by courseViewModel.downloadedLessons.collectAsState()

    val selectedCategory by courseViewModel.selectedCategory.collectAsState()
    val searchQuery by courseViewModel.searchQuery.collectAsState()

    val tutor by aiTutorViewModel.state.collectAsState()
    val tutorRepository = remember(appDiContainer) { com.rtiqa.mobile.data.repository.AiRepository(appDiContainer) }
    val tutorOwner = com.rtiqa.mobile.data.repository.TutorOwner(
        activeSession?.id, sessions.getSessionId(), sessions.getActiveOrganizationId()
    )
    LaunchedEffect(tutorOwner) { aiTutorViewModel.bind(tutorRepository, tutorOwner) }
    fun askAboutLesson(lesson: com.rtiqa.core.domain.model.Lesson) {
        if (tutor.owner != tutorOwner || !tutorRepository.current(tutorOwner)) return
        aiTutorViewModel.selectLesson(com.rtiqa.core.ai.StudyLesson(lesson.id, lesson.title, lesson.content))
        navController.navigate("ai_tutor") { launchSingleTop = true }
    }

    val quizUiState by quizViewModel.uiState.collectAsState()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: "home"
    val isArabic = userProfile.language == "ar"
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        Scaffold(
        topBar = {
            OfflineModeBanner(isOnline = isOnline, isArabic = isArabic)
        },
        bottomBar = {
            if (currentRoute in listOf("home", "courses", "ai_tutor", "quiz", "downloads", "profile")) {
                RtiqaBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { route ->
                        navController.navigate(route) {
                            popUpTo("home") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    isArabic = isArabic
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "splash",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("splash") {
                SplashScreen(
                    onSplashFinished = {
                        val destination = if (sessions.currentUserId() != null) "home" else "welcome"
                        navController.navigate(destination) {
                            popUpTo("splash") { inclusive = true }
                        }
                    }
                )
            }

            composable("welcome") {
                WelcomeScreen(
                    onNavigateToLogin = {
                        navController.navigate("login")
                    },
                    onNavigateToRegister = {
                        navController.navigate("register")
                    },
                    onContinueAsGuest = {
                        if (sessions.getSessionId() == null) resetStack("home")
                    }
                )
            }

            composable("login") {
                val loginViewModel: LoginViewModel = viewModel(factory = LoginViewModelFactory(appDiContainer.authRepository))
                LoginScreen(
                    viewModel = loginViewModel,
                    resend = auth::resend,
                    confirm = auth::confirm,
                    onNavigateToHome = { resetStack("home") },
                    onNavigateToRegister = { navController.navigate("register") },
                    onNavigateToForgotPassword = { navController.navigate("forgot_password") },
                    onBack = { navController.popBackStack() },
                    isArabic = isArabic
                )
            }

            composable("register") {
                val registerViewModel: RegisterViewModel = viewModel(factory = RegisterViewModelFactory(appDiContainer.authRepository))
                RegisterScreen(
                    viewModel = registerViewModel,
                    resend = auth::resend,
                    confirm = auth::confirm,
                    onNavigateToLogin = {
                        navController.navigate("login") {
                            popUpTo("register") { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onBack = { navController.popBackStack() },
                    isArabic = isArabic
                )
            }

            composable("forgot_password") {
                val loginViewModel: LoginViewModel = viewModel(factory = LoginViewModelFactory(appDiContainer.authRepository))
                ForgotPasswordScreen(
                    completeRecovery = auth::completeRecovery,
                    viewModel = loginViewModel,
                    onBack = { navController.popBackStack() },
                    isArabic = isArabic
                )
            }

            composable("home") {
                val enrolledCourses by courseViewModel.enrolledCourses.collectAsState()
                val completedLessonsCount by courseViewModel.completedLessonsCount.collectAsState()
                val passedQuizzesCount by courseViewModel.passedQuizzesCount.collectAsState()
                val useCoreCatalog = activeSession != null && coreCourses.isNotEmpty()
                val homeCourses = if (useCoreCatalog) coreCourses else courses
                val homeEnrolled = if (useCoreCatalog) {
                    coreCourses.filter { it.isEnrolled || it.progressPercent > 0f }.ifEmpty { coreCourses }
                } else {
                    enrolledCourses
                }

                HomeScreen(
                    userProfile = userProfile,
                    courses = homeCourses,
                    enrolledCourses = homeEnrolled,
                    completedLessonsCount = completedLessonsCount,
                    passedQuizzesCount = passedQuizzesCount,
                    onCourseClick = { courseId ->
                        courseViewModel.selectCourse(courseId)
                        navController.navigate("course_detail/$courseId")
                    },
                    onLessonClick = { lessonId ->
                        navController.navigate("lesson_player/$lessonId")
                    },
                    onNavigate = { route -> navController.navigate(route) },
                    onToggleBookmark = { id, status ->
                        if (useCoreCatalog) {
                            scope.launch { appDiContainer.courseRepository.toggleBookmark(id, !status) }
                        } else {
                            courseViewModel.toggleBookmark(id, status)
                        }
                    },
                    onToggleDownload = { id, status ->
                        if (useCoreCatalog) {
                            scope.launch {
                                if (!status) appDiContainer.downloadManager.downloadCourse(id)
                                else appDiContainer.downloadManager.deleteCourseDownload(id)
                            }
                        } else {
                            courseViewModel.toggleCourseDownload(id, status)
                        }
                    },
                    onToggleLanguage = { mainViewModel.toggleLanguage() },
                    isArabic = isArabic
                )
            }

            composable("courses") {
                val coursesListViewModel: CoursesListViewModel = viewModel(
                    factory = CoursesListViewModelFactory(appDiContainer)
                )
                val canAuthor = userProfile.isAdmin || activeSession?.isAdmin == true
                CoursesListScreen(
                    viewModel = coursesListViewModel,
                    onNavigateToDetail = { courseId ->
                        navController.navigate("course_detail/$courseId")
                    },
                    isArabic = isArabic,
                    canAuthorCourses = canAuthor
                )
            }

            composable(
                route = "course_detail/{courseId}",
                arguments = listOf(navArgument("courseId") { type = NavType.StringType })
            ) { backStack ->
                val courseId = backStack.arguments?.getString("courseId") ?: ""
                val courseDetailViewModel: CourseDetailViewModel = viewModel(
                    key = "course_detail_$courseId",
                    factory = CourseDetailViewModelFactory(appDiContainer)
                )
                val canAuthor = userProfile.isAdmin || activeSession?.isAdmin == true
                FeatureCourseDetailScreen(
                    courseId = courseId,
                    viewModel = courseDetailViewModel,
                    onBackClick = { navController.popBackStack() },
                    onNavigateToLesson = { lessonId ->
                        navController.navigate("lesson_player/$lessonId?courseId=$courseId")
                    },
                    onNavigateToQuiz = { cId ->
                        val targetCourseId = if (cId.isNotBlank()) cId else courseId
                        if (targetCourseId.isNotBlank()) {
                            navController.navigate("quiz/play/$targetCourseId")
                        } else {
                            navController.navigate("quiz")
                        }
                    },
                    isArabic = isArabic,
                    canAuthorCourses = canAuthor
                )
            }

            composable(
                route = "lesson_player/{lessonId}?courseId={courseId}",
                arguments = listOf(
                    navArgument("lessonId") { type = NavType.StringType },
                    navArgument("courseId") {
                        type = NavType.StringType
                        defaultValue = ""
                        nullable = true
                    }
                )
            ) { backStack ->
                val lessonId = backStack.arguments?.getString("lessonId") ?: ""
                val argCourseId = backStack.arguments?.getString("courseId")?.takeIf { it.isNotBlank() }
                val allLessons by courseViewModel.allLessons.collectAsState()
                val matchingLesson = allLessons.find { it.id == lessonId }
                val coreLesson by remember(lessonId) {
                    appDiContainer.database.lessonDao().observeLessonById(lessonId)
                }.collectAsState(initial = null)
                val courseId = argCourseId ?: coreLesson?.courseId ?: matchingLesson?.courseId
                val isQuizPassed = matchingLesson?.isQuizPassed == true

                val viewerViewModel: com.rtiqa.feature.lessons.LessonViewerViewModel = viewModel(
                    key = "lesson_viewer_${lessonId}_${courseId.orEmpty()}",
                    factory = com.rtiqa.feature.lessons.LessonViewerViewModelFactory(
                        completeLessonUseCase = appDiContainer.domainUseCasesContainer.completeLessonUseCase,
                        getLessonDetailUseCase = appDiContainer.domainUseCasesContainer.getLessonDetailUseCase,
                        getNextLessonUseCase = appDiContainer.domainUseCasesContainer.getNextLessonUseCase,
                        saveLessonProgressUseCase = appDiContainer.domainUseCasesContainer.saveLessonProgressUseCase,
                        getLessonsForCourseUseCase = appDiContainer.domainUseCasesContainer.getLessonsForCourseUseCase
                    )
                )

                var lookupTimedOut by androidx.compose.runtime.remember(lessonId) {
                    androidx.compose.runtime.mutableStateOf(false)
                }
                var savedResumeSeconds by androidx.compose.runtime.remember(lessonId, courseId) {
                    androidx.compose.runtime.mutableStateOf(0)
                }

                androidx.compose.runtime.LaunchedEffect(lessonId, courseId) {
                    if (lessonId.isNotBlank() && !courseId.isNullOrBlank()) {
                        viewerViewModel.onAction(
                            com.rtiqa.feature.lessons.LessonViewerUiAction.InitializeLesson(
                                lessonId = lessonId,
                                courseId = courseId
                            )
                        )
                        val resume = runCatching {
                            appDiContainer.courseRepository.getLearningResume(courseId)
                        }.getOrNull()
                        if (resume != null && resume.lastLessonId == lessonId) {
                            savedResumeSeconds = resume.lastPositionSeconds.coerceAtLeast(0)
                        }
                    } else if (lessonId.isNotBlank()) {
                        val fetchJob = launch {
                            appDiContainer.courseRepository.getLessonById(lessonId).collect { }
                        }
                        kotlinx.coroutines.delay(3000)
                        if (coreLesson == null) lookupTimedOut = true
                        fetchJob.cancel()
                    }
                }

                val uiState by viewerViewModel.uiState.collectAsState()

                val effectiveUiState = when {
                    !courseId.isNullOrBlank() -> uiState
                    lookupTimedOut -> uiState.copy(
                        isLoading = false,
                        errorMessage = if (isArabic) "تعذر العثور على الدرس المطلوب" else "Requested lesson could not be found"
                    )
                    else -> uiState.copy(isLoading = true)
                }

                com.rtiqa.feature.lessons.LessonDetailsScreen(
                    onAskTutor = ::askAboutLesson,
                    tutorArabic = isArabic,
                    uiState = effectiveUiState,
                    onAction = { viewerViewModel.onAction(it) },
                    onBack = { navController.popBackStack() },
                    onStartQuiz = {
                        val targetCourseId = courseId ?: ""
                        if (targetCourseId.isNotBlank()) {
                            navController.navigate("quiz/play/$targetCourseId?lessonId=$lessonId")
                        } else {
                            navController.navigate("quiz")
                        }
                    },
                    onNavigateToLesson = { targetLessonId ->
                        val courseQuery = courseId?.takeIf { it.isNotBlank() }?.let { "?courseId=$it" } ?: ""
                        navController.navigate("lesson_player/$targetLessonId$courseQuery")
                    },
                    isQuizPassed = isQuizPassed,
                    durationMinutes = matchingLesson?.durationMinutes,
                    isArabic = isArabic,
                    initialPositionSeconds = savedResumeSeconds,
                    onSaveResume = { seconds ->
                        val targetCourseId = courseId ?: return@LessonDetailsScreen
                        if (lessonId.isNotBlank()) {
                            scope.launch {
                                runCatching {
                                    appDiContainer.courseRepository.saveLearningResume(
                                        courseId = targetCourseId,
                                        lessonId = lessonId,
                                        positionSeconds = seconds.coerceAtLeast(0)
                                    )
                                }
                            }
                        }
                    },
                    onAskAiAboutLesson = { prompt ->
                        aiTutorViewModel.updateInputText(prompt)
                        navController.navigate("ai_tutor")
                    }
                )
            }

            composable(
                route = "quiz/play/{courseId}?lessonId={lessonId}",
                arguments = listOf(
                    navArgument("courseId") { type = NavType.StringType },
                    navArgument("lessonId") {
                        type = NavType.StringType
                        defaultValue = ""
                        nullable = true
                    }
                )
            ) { backStack ->
                val courseId = backStack.arguments?.getString("courseId") ?: ""
                val lessonId = backStack.arguments?.getString("lessonId") ?: ""
                val allLessons by courseViewModel.allLessons.collectAsState()
                val wasAlreadyPassed = allLessons.find { it.id == lessonId }?.isQuizPassed == true

                val quizPlayViewModel: com.rtiqa.feature.quiz.QuizPlayViewModel = viewModel(
                    key = "quiz_play_${courseId}_$lessonId",
                    factory = com.rtiqa.feature.quiz.QuizPlayViewModelFactory(
                        getQuizForCourseUseCase = appDiContainer.domainUseCasesContainer.getQuizForCourseUseCase,
                        submitQuizResultUseCase = appDiContainer.domainUseCasesContainer.submitQuizResultUseCase,
                        evaluateQuizAnswersUseCase = appDiContainer.domainUseCasesContainer.evaluateQuizAnswersUseCase
                    )
                )

                androidx.compose.runtime.LaunchedEffect(courseId, lessonId) {
                    if (courseId.isNotBlank()) {
                        quizPlayViewModel.onAction(
                            com.rtiqa.feature.quiz.QuizPlayUiAction.LoadQuizForCourse(
                                courseId = courseId,
                                lessonId = lessonId
                            )
                        )
                    }
                }

                val quizState by quizPlayViewModel.uiState.collectAsState()

                com.rtiqa.feature.quiz.QuizPlayScreen(
                    uiState = quizState,
                    onAction = { quizPlayViewModel.onAction(it) },
                    onBack = { navController.popBackStack() },
                    onQuizCompleted = { isPassed, xpEarned ->
                        if (isPassed && lessonId.isNotBlank()) {
                            courseViewModel.markLessonQuizPassed(lessonId, courseId, true)
                            scope.launch {
                                appDiContainer.courseRepository.markLessonCompleted(lessonId, courseId)
                            }
                        }
                        if (isPassed && !wasAlreadyPassed && xpEarned > 0) {
                            mainViewModel.addRewards(xpEarned, 0)
                        }
                    },
                    isArabic = isArabic
                )
            }

            composable("ai_tutor") {
                if (tutor.owner == tutorOwner && tutorRepository.current(tutorOwner)) {
                    key(tutorOwner, tutor.lesson?.id) {
                        AiTutorScreen(tutor, aiTutorViewModel, isArabic, isOnline) {
                            navController.navigate("play_and_learn") { launchSingleTop = true }
                        }
                    }
                } else {
                    androidx.compose.material3.CircularProgressIndicator()
                }
            }

            composable("quiz") {
                val selectedCourseId by courseViewModel.selectedCourseId.collectAsState()
                val allCourses by courseViewModel.filteredCourses.collectAsState()
                val effectiveCourseId = if (activeSession != null && coreCourses.isNotEmpty() && coreCourses.none { it.id == selectedCourseId }) {
                    coreCourses.first().id
                } else {
                    selectedCourseId.ifBlank { allCourses.firstOrNull()?.id ?: "" }
                }

                val quizPlayViewModel: com.rtiqa.feature.quiz.QuizPlayViewModel = viewModel(
                    key = "quiz_play_tab_$effectiveCourseId",
                    factory = com.rtiqa.feature.quiz.QuizPlayViewModelFactory(
                        getQuizForCourseUseCase = appDiContainer.domainUseCasesContainer.getQuizForCourseUseCase,
                        submitQuizResultUseCase = appDiContainer.domainUseCasesContainer.submitQuizResultUseCase,
                        evaluateQuizAnswersUseCase = appDiContainer.domainUseCasesContainer.evaluateQuizAnswersUseCase
                    )
                )

                androidx.compose.runtime.LaunchedEffect(effectiveCourseId) {
                    if (effectiveCourseId.isNotBlank()) {
                        quizPlayViewModel.onAction(
                            com.rtiqa.feature.quiz.QuizPlayUiAction.LoadQuizForCourse(
                                courseId = effectiveCourseId
                            )
                        )
                    }
                }

                val quizState by quizPlayViewModel.uiState.collectAsState()

                com.rtiqa.feature.quiz.QuizPlayScreen(
                    uiState = quizState,
                    onAction = { quizPlayViewModel.onAction(it) },
                    onBack = { navController.popBackStack() },
                    onQuizCompleted = { isPassed, xpEarned ->
                        if (xpEarned > 0) {
                            mainViewModel.addRewards(xpEarned, 0)
                        }
                    },
                    isArabic = isArabic
                )
            }

            composable("downloads") {
                val effectiveDownloadedCourses = if (activeSession != null && coreCourses.isNotEmpty()) {
                    coreCourses.filter { it.isDownloaded }
                } else {
                    downloadedCourses
                }
                DownloadsScreen(
                    downloadedCourses = effectiveDownloadedCourses,
                    downloadedLessons = downloadedLessons,
                    onLessonClick = { lessonId ->
                        courseViewModel.selectLesson(lessonId)
                        navController.navigate("lesson_player/$lessonId")
                    },
                    onCourseClick = { courseId ->
                        courseViewModel.selectCourse(courseId)
                        navController.navigate("course_detail/$courseId")
                    },
                    isArabic = isArabic
                )
            }

            composable("profile") {
                ProfileScreen(
                    userProfile = userProfile,
                    onNavigateToAdmin = { navController.navigate("admin_dashboard") },
                    onNavigateToTeacherDashboard = { navController.navigate("teacher_dashboard") },
                    onNavigateToIdentitySecurity = { navController.navigate("identity_security") },
                    onLogin = { navController.navigate("login") },
                    onRegister = { navController.navigate("register") },
                    onLogout = { signOut(false) },
                    isArabic = isArabic
                )
            }

            composable("identity_security") {
                val uid = activeSession?.id
                val sid = sessions.getSessionId()
                if (uid == null || sid == null || sessions.currentUserId() != uid) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else androidx.compose.runtime.key(sid) {
                    fun requireOwner() = check(sessions.getSessionId() == sid && sessions.currentUserId() == uid)
                    com.rtiqa.mobile.ui.screens.IdentitySecurityScreen(
                        isArabic = isArabic,
                        onBack = { navController.popBackStack() },
                        loadProfile = {
                            requireOwner()
                            appDiContainer.apiService.getUserProfile().body()?.takeIf {
                                it.id == uid && sessions.getSessionId() == sid
                            }
                        },
                        rename = { name -> auth.rename(sid, name) is RtiqaResult.Success },
                        logoutEverywhere = { requireOwner(); signOut(true) },
                        requestReview = { action ->
                            requireOwner()
                            appDiContainer.restNetworkClient.api.requestPrivacyReview(action)
                        }
                    )
                }
            }

            composable("admin_dashboard") {
                val adminViewModel: AdminDashboardViewModel = viewModel()
                val adminUiState by adminViewModel.uiState.collectAsState()
                AdminScreen(
                    uiState = adminUiState,
                    onAction = { action -> adminViewModel.onAction(action) },
                    onBack = { navController.popBackStack() },
                    onNavigateToAcademicPlatform = { navController.navigate("academic_platform") },
                    onNavigateToAcademicStructure = { navController.navigate("academic_structure") },
                    onNavigateToSchools = { navController.navigate("schools_management") },
                    onNavigateToUsers = { navController.navigate("users_management") },
                    onNavigateToClasses = { navController.navigate("classes_management") },
                    onNavigateToTeacherDashboard = { navController.navigate("teacher_dashboard") }
                )
            }

            composable("teacher_dashboard") {
                val teacherViewModel: TeacherDashboardViewModel = viewModel()
                val teacherUiState by teacherViewModel.uiState.collectAsState()
                TeacherDashboardScreen(
                    uiState = teacherUiState,
                    uiEvent = teacherViewModel.uiEvent,
                    onAction = { action -> teacherViewModel.onAction(action) },
                    onBack = { navController.popBackStack() },
                    onNavigateToClasses = { navController.navigate("classes_management") },
                    onNavigateToAcademicPlatform = { navController.navigate("academic_platform") }
                )
            }

            composable("classes_management") {
                val classesViewModel: ClassesViewModel = viewModel(
                    factory = ClassesViewModelFactory(
                        getClassesForSchoolUseCase = appDiContainer.domainUseCasesContainer.getClassesForSchoolUseCase!!,
                        saveClassUseCase = appDiContainer.domainUseCasesContainer.saveClassUseCase!!,
                        deleteClassUseCase = appDiContainer.domainUseCasesContainer.deleteClassUseCase!!,
                        reorderClassesUseCase = appDiContainer.domainUseCasesContainer.reorderClassesUseCase!!,
                        getSchoolsUseCase = appDiContainer.domainUseCasesContainer.getSchoolsUseCase!!,
                        preferencesDataStore = appDiContainer.preferencesDataStore
                    )
                )
                val classesUiState by classesViewModel.uiState.collectAsState()
                ClassesScreen(
                    uiState = classesUiState,
                    onAction = { action -> classesViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("users_management") {
                val userViewModel: UserManagementViewModel = viewModel(
                    factory = UserViewModelFactory(
                        getUsersForSchoolUseCase = appDiContainer.domainUseCasesContainer.getUsersForSchoolUseCase!!,
                        saveEnterpriseMemberUseCase = appDiContainer.domainUseCasesContainer.saveEnterpriseMemberUseCase!!,
                        deleteEnterpriseMemberUseCase = appDiContainer.domainUseCasesContainer.deleteEnterpriseMemberUseCase!!,
                        getSchoolsUseCase = appDiContainer.domainUseCasesContainer.getSchoolsUseCase!!,
                        preferencesDataStore = appDiContainer.preferencesDataStore
                    )
                )
                val userUiState by userViewModel.uiState.collectAsState()
                UsersScreen(
                    uiState = userUiState,
                    onAction = { action -> userViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("academic_structure") {
                val academicStructureViewModel: com.rtiqa.feature.admin.academic.AcademicStructureViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                    factory = com.rtiqa.feature.admin.academic.AcademicStructureViewModelFactory(
                        getAcademicYearsUseCase = appDiContainer.domainUseCasesContainer.getAcademicYearsUseCase!!,
                        saveAcademicYearUseCase = appDiContainer.domainUseCasesContainer.saveAcademicYearUseCase!!,
                        deleteAcademicYearUseCase = appDiContainer.domainUseCasesContainer.deleteAcademicYearUseCase!!,
                        getSemestersUseCase = appDiContainer.domainUseCasesContainer.getSemestersUseCase!!,
                        saveSemesterUseCase = appDiContainer.domainUseCasesContainer.saveSemesterUseCase!!,
                        deleteSemesterUseCase = appDiContainer.domainUseCasesContainer.deleteSemesterUseCase!!,
                        getGradeLevelsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getGradeLevelsForSchoolUseCase!!,
                        saveGradeLevelUseCase = appDiContainer.domainUseCasesContainer.saveGradeLevelUseCase!!,
                        deleteGradeLevelUseCase = appDiContainer.domainUseCasesContainer.deleteGradeLevelUseCase!!,
                        getDepartmentsUseCase = appDiContainer.domainUseCasesContainer.getDepartmentsUseCase!!,
                        saveDepartmentUseCase = appDiContainer.domainUseCasesContainer.saveDepartmentUseCase!!,
                        deleteDepartmentUseCase = appDiContainer.domainUseCasesContainer.deleteDepartmentUseCase!!,
                        getMajorsUseCase = appDiContainer.domainUseCasesContainer.getMajorsUseCase!!,
                        saveMajorUseCase = appDiContainer.domainUseCasesContainer.saveMajorUseCase!!,
                        deleteMajorUseCase = appDiContainer.domainUseCasesContainer.deleteMajorUseCase!!,
                        getSubjectsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getSubjectsForSchoolUseCase!!,
                        saveSubjectUseCase = appDiContainer.domainUseCasesContainer.saveSubjectUseCase!!,
                        deleteSubjectUseCase = appDiContainer.domainUseCasesContainer.deleteSubjectUseCase!!,
                        getSectionsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getSectionsForSchoolUseCase!!,
                        saveSectionUseCase = appDiContainer.domainUseCasesContainer.saveSectionUseCase!!,
                        deleteSectionUseCase = appDiContainer.domainUseCasesContainer.deleteSectionUseCase!!,
                        getStudyPlansUseCase = appDiContainer.domainUseCasesContainer.getStudyPlansUseCase!!,
                        saveStudyPlanUseCase = appDiContainer.domainUseCasesContainer.saveStudyPlanUseCase!!,
                        deleteStudyPlanUseCase = appDiContainer.domainUseCasesContainer.deleteStudyPlanUseCase!!
                    )
                )
                val academicUiState by academicStructureViewModel.uiState.collectAsState()
                com.rtiqa.feature.admin.academic.AcademicStructureScreen(
                    uiState = academicUiState,
                    onAction = { action -> academicStructureViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("schools_management") {
                val schoolViewModel: SchoolViewModel = viewModel(
                    factory = SchoolViewModelFactory(
                        getSchoolsUseCase = appDiContainer.domainUseCasesContainer.getSchoolsUseCase!!,
                        saveSchoolUseCase = appDiContainer.domainUseCasesContainer.saveSchoolUseCase!!,
                        deleteSchoolUseCase = appDiContainer.domainUseCasesContainer.deleteSchoolUseCase!!,
                        getStudentsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getStudentsForSchoolUseCase!!,
                        getTeachersForSchoolUseCase = appDiContainer.domainUseCasesContainer.getTeachersForSchoolUseCase!!,
                        getSectionsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getSectionsForSchoolUseCase!!,
                        getSubjectsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getSubjectsForSchoolUseCase!!,
                        getCoursesForSchoolUseCase = appDiContainer.domainUseCasesContainer.getCoursesForSchoolUseCase,
                        getAssessmentsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getAssessmentsForSchoolUseCase,
                        saveEnterpriseMemberUseCase = appDiContainer.domainUseCasesContainer.saveEnterpriseMemberUseCase,
                        saveCourseUseCase = appDiContainer.domainUseCasesContainer.saveCourseUseCase,
                        saveAssessmentUseCase = appDiContainer.domainUseCasesContainer.saveAssessmentUseCase,
                        getGradeLevelsForSchoolUseCase = appDiContainer.domainUseCasesContainer.getGradeLevelsForSchoolUseCase,
                        saveGradeLevelUseCase = appDiContainer.domainUseCasesContainer.saveGradeLevelUseCase,
                        deleteGradeLevelUseCase = appDiContainer.domainUseCasesContainer.deleteGradeLevelUseCase,
                        getClassesForSchoolUseCase = appDiContainer.domainUseCasesContainer.getClassesForSchoolUseCase,
                        saveClassUseCase = appDiContainer.domainUseCasesContainer.saveClassUseCase,
                        deleteClassUseCase = appDiContainer.domainUseCasesContainer.deleteClassUseCase,
                        getAcademicYearsUseCase = appDiContainer.domainUseCasesContainer.getAcademicYearsUseCase,
                        saveAcademicYearUseCase = appDiContainer.domainUseCasesContainer.saveAcademicYearUseCase,
                        deleteAcademicYearUseCase = appDiContainer.domainUseCasesContainer.deleteAcademicYearUseCase,
                        saveSectionUseCase = appDiContainer.domainUseCasesContainer.saveSectionUseCase,
                        deleteSectionUseCase = appDiContainer.domainUseCasesContainer.deleteSectionUseCase,
                        saveSubjectUseCase = appDiContainer.domainUseCasesContainer.saveSubjectUseCase,
                        deleteSubjectUseCase = appDiContainer.domainUseCasesContainer.deleteSubjectUseCase,
                        preferencesDataStore = appDiContainer.preferencesDataStore
                    )
                )
                val schoolUiState by schoolViewModel.uiState.collectAsState()
                SchoolsScreen(
                    uiState = schoolUiState,
                    onAction = { action -> schoolViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }

            
            composable(com.rtiqa.feature.lessons.LessonRoutes.VIEWER) { backStackEntry ->
                val lessonId = backStackEntry.arguments?.getString("lessonId") ?: ""
                val allLessons by courseViewModel.allLessons.collectAsState()
                val coreLesson by remember(lessonId) {
                    appDiContainer.database.lessonDao().observeLessonById(lessonId)
                }.collectAsState(initial = null)
                val resolvedCourseId = coreLesson?.courseId
                    ?: allLessons.find { it.id == lessonId }?.courseId
                    ?: ""
                val viewModel: com.rtiqa.feature.lessons.LessonViewerViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                    key = "lesson_route_${lessonId}_$resolvedCourseId",
                    factory = com.rtiqa.feature.lessons.LessonViewerViewModelFactory(
                        completeLessonUseCase = appDiContainer.domainUseCasesContainer.completeLessonUseCase,
                        getLessonDetailUseCase = appDiContainer.domainUseCasesContainer.getLessonDetailUseCase,
                        getNextLessonUseCase = appDiContainer.domainUseCasesContainer.getNextLessonUseCase,
                        saveLessonProgressUseCase = appDiContainer.domainUseCasesContainer.saveLessonProgressUseCase,
                        getLessonsForCourseUseCase = appDiContainer.domainUseCasesContainer.getLessonsForCourseUseCase
                    )
                )

                androidx.compose.runtime.LaunchedEffect(lessonId, resolvedCourseId) {
                    if (lessonId.isNotBlank() && resolvedCourseId.isNotBlank()) {
                        viewModel.onAction(com.rtiqa.feature.lessons.LessonViewerUiAction.InitializeLesson(lessonId, resolvedCourseId))
                    }
                }

                val uiState by viewModel.uiState.collectAsState()

                com.rtiqa.feature.lessons.LessonDetailsScreen(
                    onAskTutor = ::askAboutLesson,
                    tutorArabic = isArabic,
                    uiState = uiState,
                    onAction = { viewModel.onAction(it) },
                    onBack = { navController.popBackStack() },
                    onStartQuiz = {
                        if (resolvedCourseId.isNotBlank()) {
                            navController.navigate("quiz/play/$resolvedCourseId?lessonId=$lessonId")
                        } else {
                            navController.navigate("quiz")
                        }
                    },
                    onNavigateToLesson = { targetId ->
                        val courseQuery = resolvedCourseId.takeIf { it.isNotBlank() }?.let { "?courseId=$it" } ?: ""
                        navController.navigate("lesson_player/$targetId$courseQuery")
                    }
                )
            }

            composable("academic_platform") {
                val academicViewModel: com.rtiqa.mobile.ui.viewmodel.AcademicPlatformViewModel = viewModel()
                val academicUiState by academicViewModel.uiState.collectAsState()
                com.rtiqa.mobile.ui.screens.AcademicPlatformScreen(
                    uiState = academicUiState,
                    onAction = { action -> academicViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("settings") {
                SettingsScreen(
                    tutorOnline = isOnline,
                    userProfile = userProfile,
                    isOnline = isOnline,
                    onBack = { navController.popBackStack() },
                    onToggleLanguage = { mainViewModel.toggleLanguage() },
                    onToggleTheme = { mainViewModel.toggleTheme() },
                    onToggleOfflineAutoSync = { mainViewModel.toggleOfflineAutoSync() },
                    isArabic = isArabic
                )
            }

            composable(route = "gradebook_classes") {
                val selectorViewModel: GradebookClassSelectorViewModel = viewModel(
                    factory = GradebookClassSelectorViewModelFactory(
                        getAcademicClassesUseCase = appDiContainer.domainUseCasesContainer.getAcademicClassesUseCase
                    )
                )
                val selectorUiState by selectorViewModel.uiState.collectAsState()
                GradebookClassSelectorScreen(
                    uiState = selectorUiState,
                    onClassClick = { classId ->
                        navController.navigate(
                            GradebookDestinations.createRoute(classId)
                        )
                    },
                    onRefresh = { selectorViewModel.refresh() },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "gradebook/{classId}",
                arguments = listOf(navArgument("classId") { type = NavType.StringType })
            ) { backStackEntry ->
                val classId = backStackEntry.arguments?.getString("classId")?.takeIf { it.isNotBlank() }
                val gradebookViewModel: AcademicGradebookViewModel = viewModel(
                    key = classId?.let { "gradebook_$it" },
                    factory = AcademicGradebookViewModelFactory(
                        getClassGradebookUseCase = appDiContainer.domainUseCasesContainer.getClassGradebookUseCase,
                        initialClassId = classId
                    )
                )
                val gradebookUiState by gradebookViewModel.uiState.collectAsState()
                AcademicGradebookScreen(
                    uiState = gradebookUiState,
                    onAction = { action -> gradebookViewModel.onAction(action) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("challenges_hub") {
                val challengesViewModel: com.rtiqa.mobile.ui.challenges.ChallengesViewModel = viewModel()
                com.rtiqa.mobile.ui.challenges.ChallengesHubScreen(
                    viewModel = challengesViewModel,
                    isArabic = isArabic,
                    onBack = { navController.popBackStack() },
                    onClaimReward = { xp, coins ->
                        if (xp > 0 || coins > 0) {
                            mainViewModel.addRewards(xp, coins)
                            scope.launch {
                                try {
                                    val payloadJson = org.json.JSONObject().apply {
                                        put("type", "challenge_record")
                                        put("xp", xp)
                                        put("coins", coins)
                                        put("is_completed", true)
                                        put("is_reward_claimed", true)
                                        put("reset_timestamp", System.currentTimeMillis())
                                    }.toString()
                                    appDiContainer.offlineSyncManager.enqueueOfflineAction("challenge_record", payloadJson)
                                } catch (e: Exception) {
                                    android.util.Log.w("RtiqaNavGraph", "Could not queue challenge sync: ${e.message}")
                                }
                            }
                        }
                    }
                )
            }

            composable("play_and_learn") {
                val currentOwner by gamesViewModel.gameOwnerKey.collectAsState()
                val owner = currentOwner
                if (owner == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator()
                    }
                } else {
                    key(owner) {
                        com.rtiqa.mobile.ui.games.garden.GardenScreen(
                            owner = owner,
                            store = gamesViewModel.gardenProgress,
                            isArabic = isArabic,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            composable("games_hub") {
                com.rtiqa.mobile.ui.games.GamesHubScreen(
                    viewModel = gamesViewModel,
                    onOpenGarden = { navController.navigate("play_and_learn") { launchSingleTop = true } },
                    isArabic = isArabic,
                    onBack = { navController.popBackStack() },
                    onLaunchGame = { gameType, difficulty, ageGroup ->
                        navController.navigate("game_play/${gameType.name}/${difficulty.name}?ageGroup=${ageGroup.name}")
                    }
                )
            }

            composable(
                route = "game_play/{gameType}/{difficulty}?ageGroup={ageGroup}",
                arguments = listOf(
                    navArgument("gameType") { type = NavType.StringType },
                    navArgument("difficulty") { type = NavType.StringType },
                    navArgument("ageGroup") {
                        type = NavType.StringType
                        defaultValue = com.rtiqa.mobile.ui.games.AgeGroup.JUNIORS.name
                    }
                )
            ) { backStackEntry ->
                val gameTypeName = backStackEntry.arguments?.getString("gameType") ?: "MATH_SPEED"
                val diffName = backStackEntry.arguments?.getString("difficulty") ?: "MEDIUM"
                val ageGroupName = backStackEntry.arguments?.getString("ageGroup")
                val gameType = try { com.rtiqa.mobile.ui.games.GameType.valueOf(gameTypeName) } catch (e: Exception) { com.rtiqa.mobile.ui.games.GameType.MATH_SPEED }
                val difficulty = try { com.rtiqa.mobile.ui.games.GameDifficulty.valueOf(diffName) } catch (e: Exception) { com.rtiqa.mobile.ui.games.GameDifficulty.MEDIUM }
                val gamesUiState by gamesViewModel.uiState.collectAsState()
                val ageGroup = ageGroupName?.let { com.rtiqa.mobile.ui.games.AgeGroup.fromCode(it) } ?: gamesUiState.selectedAgeGroup

                val onSubmitRound: (com.rtiqa.mobile.ui.games.GameRoundSubmission) -> Unit = { submission ->
                    gamesViewModel.submitCompletedRound(submission) { xpEarned, coinsEarned ->
                        mainViewModel.addGameOptimisticRewards(xpEarned, coinsEarned)
                    }
                }
                val onExitGame: () -> Unit = {
                    gamesViewModel.clearLastSubmissionResult()
                    navController.popBackStack()
                }

                when (gameType) {
                    com.rtiqa.mobile.ui.games.GameType.MATH_SPEED -> {
                        val mathOwner by gamesViewModel.gameOwnerKey.collectAsState()
                        val owner = mathOwner
                        if (owner == null) {
                            androidx.compose.material3.CircularProgressIndicator()
                        } else {
                            key(owner, difficulty, ageGroup) {
                                com.rtiqa.mobile.ui.games.MathGameScreen(
                                    difficulty = difficulty,
                                    ageGroup = ageGroup,
                                    isArabic = isArabic,
                                    submissionResult = gamesUiState.lastSubmissionResult,
                                    onBack = onExitGame,
                                    onSubmitRound = onSubmitRound,
                                    draftStore = gamesViewModel.mathDraftStore,
                                    draftKey = com.rtiqa.mobile.ui.games.MathDraftKey(owner, difficulty, ageGroup),
                                    onSubmitPersistedRound = { submission -> gamesViewModel.submitMathRound(owner, submission) }
                                )
                            }
                        }
                    }
                    com.rtiqa.mobile.ui.games.GameType.MEMORY_MATRIX -> {
                        val owner = gamesUiState.ownerKey
                        if (owner == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                androidx.compose.material3.CircularProgressIndicator()
                            }
                        } else {
                            com.rtiqa.mobile.ui.games.MemoryGameScreen(
                                difficulty = difficulty,
                                ageGroup = ageGroup,
                                isArabic = isArabic,
                                submissionResult = gamesUiState.lastSubmissionResult,
                                onBack = onExitGame,
                                onSubmitRound = onSubmitRound,
                                ownerKey = owner
                            )
                        }
                    }
                    com.rtiqa.mobile.ui.games.GameType.LOGIC_PUZZLE -> {
                        com.rtiqa.mobile.ui.games.LogicGameScreen(
                            difficulty = difficulty,
                            ageGroup = ageGroup,
                            isArabic = isArabic,
                            submissionResult = gamesUiState.lastSubmissionResult,
                            onBack = onExitGame,
                            onSubmitRound = onSubmitRound
                        )
                    }
                    com.rtiqa.mobile.ui.games.GameType.WORD_VOCAB -> {
                        com.rtiqa.mobile.ui.games.WordGameScreen(
                            difficulty = difficulty,
                            ageGroup = ageGroup,
                            isArabic = isArabic,
                            submissionResult = gamesUiState.lastSubmissionResult,
                            onBack = onExitGame,
                            onSubmitRound = onSubmitRound
                        )
                    }
                    com.rtiqa.mobile.ui.games.GameType.SCIENCE_TRIVIA -> {
                        com.rtiqa.mobile.ui.games.ScienceGameScreen(
                            difficulty = difficulty,
                            ageGroup = ageGroup,
                            isArabic = isArabic,
                            submissionResult = gamesUiState.lastSubmissionResult,
                            onBack = onExitGame,
                            onSubmitRound = onSubmitRound
                        )
                    }
                }
            }

            composable("tournaments_hub") {
                val tournamentsViewModel: com.rtiqa.mobile.ui.tournaments.TournamentsViewModel = viewModel()
                com.rtiqa.mobile.ui.tournaments.TournamentsHubScreen(
                    viewModel = tournamentsViewModel,
                    isArabic = isArabic,
                    onBack = { navController.popBackStack() },
                    onStartTournament = { tournament ->
                        navController.navigate("tournament_play")
                    },
                    onViewLeaderboard = { tournament ->
                        navController.navigate("tournament_leaderboard")
                    }
                )
            }

            composable("tournament_play") {
                val tournamentsViewModel: com.rtiqa.mobile.ui.tournaments.TournamentsViewModel = viewModel()
                com.rtiqa.mobile.ui.tournaments.TournamentPlayScreen(
                    viewModel = tournamentsViewModel,
                    isArabic = isArabic,
                    onBack = { navController.popBackStack() },
                    onViewLeaderboard = {
                        navController.navigate("tournament_leaderboard") {
                            popUpTo("tournaments_hub")
                        }
                    }
                )
            }

            composable("tournament_leaderboard") {
                val tournamentsViewModel: com.rtiqa.mobile.ui.tournaments.TournamentsViewModel = viewModel()
                com.rtiqa.mobile.ui.tournaments.TournamentLeaderboardScreen(
                    viewModel = tournamentsViewModel,
                    isArabic = isArabic,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
}

object GradebookDestinations {
    const val SELECTOR_ROUTE = "gradebook_classes"
    const val ROUTE = "gradebook/{classId}"

    fun createRoute(classId: String): String {
        require(classId.isNotBlank()) { "classId must not be blank" }
        return "gradebook/$classId"
    }
}
