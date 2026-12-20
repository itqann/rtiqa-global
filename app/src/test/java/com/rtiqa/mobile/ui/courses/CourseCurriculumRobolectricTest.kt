package com.rtiqa.mobile.ui.courses

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.core.network.api.NetworkAiGenerateRequest
import com.rtiqa.core.network.api.NetworkAiGenerateResponse
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.local.entity.CourseEntity
import com.rtiqa.mobile.data.local.entity.LessonEntity
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.network.api.TutorAvailability
import com.rtiqa.core.network.api.TutorSession
import com.rtiqa.mobile.data.repository.ExerciseRequest
import com.rtiqa.mobile.data.repository.TutorIssue
import com.rtiqa.mobile.data.repository.TutorOwner
import com.rtiqa.mobile.data.repository.fetchTutorExercise
import com.rtiqa.mobile.ui.tutor.TutorFlowTest
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithText
import com.rtiqa.mobile.data.repository.CourseRepository
import com.rtiqa.mobile.domain.model.Course
import com.rtiqa.mobile.domain.model.CourseCategory
import com.rtiqa.mobile.domain.model.Lesson
import com.rtiqa.mobile.ui.screens.AiTutorScreen
import com.rtiqa.mobile.ui.screens.CourseDetailScreen
import com.rtiqa.mobile.ui.screens.CoursesScreen
import com.rtiqa.mobile.ui.screens.LessonPlayerScreen
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class CourseCurriculumRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: RtiqaDatabase
    private lateinit var courseRepository: CourseRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        courseRepository = CourseRepository(
            courseDao = db.courseDao(),
            lessonDao = db.lessonDao(),
            syncQueueDao = db.syncQueueDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun fakeApiService(
        availability: TutorAvailability = TutorAvailability(available = true, schoolReview = true),
        handler: (NetworkAiGenerateRequest, TutorSession) -> Response<NetworkAiGenerateResponse>
    ): RtiqaApiService = Proxy.newProxyInstance(
        RtiqaApiService::class.java.classLoader,
        arrayOf(RtiqaApiService::class.java)
    ) { _, method, args ->
        when (method.name) {
            "tutorAvailability" -> Response.success(availability)
            "generateAiGuidance" -> {
                val arguments = checkNotNull(args)
                try {
                    handler(arguments[0] as NetworkAiGenerateRequest, arguments[1] as TutorSession)
                } catch (failure: IOException) {
                    // Retrofit suspend calls deliver network failures to the continuation.
                    // Throwing a checked IOException directly from a Java Proxy instead
                    // wraps it in UndeclaredThrowableException and misclassifies the failure.
                    @Suppress("UNCHECKED_CAST")
                    val continuation = arguments.last() as
                        kotlin.coroutines.Continuation<Response<NetworkAiGenerateResponse>>
                    continuation.resumeWith(Result.failure(failure))
                    kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
                }
            }
            else -> throw UnsupportedOperationException("Unexpected API call: ${method.name}")
        }
    } as RtiqaApiService

    private fun sampleCourse(
        id: String = "c1",
        isEnrolled: Boolean = false,
        isBookmarked: Boolean = false,
        isDownloaded: Boolean = false,
        progressPercent: Float = 0f
    ) = Course(
        id = id,
        title = "Global Algebra Foundations",
        titleAr = "أساسيات الجبر العالمي",
        category = "MATH",
        categoryAr = "الرياضيات",
        description = "Structured interactive algebra course.",
        descriptionAr = "مقرر جبر تفاعلي منظم.",
        rating = 4.8f,
        durationMinutes = 90,
        totalLessons = 2,
        enrolledCount = 120,
        imageResName = "img_course_ai_1785095326156",
        level = "Beginner",
        tags = listOf("algebra", "k12"),
        progressPercent = progressPercent,
        isBookmarked = isBookmarked,
        isDownloaded = isDownloaded,
        isEnrolled = isEnrolled
    )

    private fun sampleLessons(courseId: String = "c1") = listOf(
        Lesson(
            id = "l1",
            courseId = courseId,
            title = "Linear Equations",
            titleAr = "المعادلات الخطية",
            durationMinutes = 15,
            order = 1,
            videoUrl = "",
            audioUrl = "",
            contentMarkdown = "Solve x + 3 = 7 by subtracting 3 from both sides.",
            contentMarkdownAr = "حل المعادلة س + 3 = 7 بطرح 3 من الطرفين.",
            isCompleted = false,
            isDownloaded = true,
            hasQuiz = false,
            isQuizPassed = false
        ),
        Lesson(
            id = "l2",
            courseId = courseId,
            title = "Quadratic Basics",
            titleAr = "أساسيات المعادلة التربيعية",
            durationMinutes = 20,
            order = 2,
            videoUrl = "",
            audioUrl = "",
            contentMarkdown = "Explore roots of ax^2 + bx + c = 0.",
            contentMarkdownAr = "استكشف جذور المعادلة التربيعية.",
            isCompleted = false,
            isDownloaded = false,
            hasQuiz = true,
            isQuizPassed = false
        )
    )

    @Test
    fun `course repository persists enroll, bookmark, offline download, progress, and sync queue`() = runBlocking {
        db.courseDao().insertCourses(
            listOf(
                CourseEntity(
                    id = "course-101",
                    title = "Physics Lab",
                    titleAr = "مختبر الفيزياء",
                    category = "PHYSICS",
                    categoryAr = "الفيزياء",
                    description = "Mechanics",
                    descriptionAr = "الميكانيكا",
                    rating = 4.9f,
                    durationMinutes = 60,
                    totalLessons = 2,
                    enrolledCount = 50,
                    imageResName = "img_course_ai_1785095326156",
                    level = "Intermediate",
                    tagsCsv = "physics,lab"
                )
            )
        )
        db.lessonDao().insertLessons(
            listOf(
                LessonEntity(
                    id = "les-1",
                    courseId = "course-101",
                    title = "Force",
                    titleAr = "القوة",
                    durationMinutes = 15,
                    orderIndex = 1,
                    videoUrl = "",
                    audioUrl = "",
                    contentMarkdown = "F = ma",
                    contentMarkdownAr = "القوة = الكتلة × التسارع"
                ),
                LessonEntity(
                    id = "les-2",
                    courseId = "course-101",
                    title = "Energy",
                    titleAr = "الطاقة",
                    durationMinutes = 15,
                    orderIndex = 2,
                    videoUrl = "",
                    audioUrl = "",
                    contentMarkdown = "KE = 1/2 mv^2",
                    contentMarkdownAr = "الطاقة الحركية",
                    hasQuiz = true
                )
            )
        )

        courseRepository.toggleEnrollment("course-101", true)
        courseRepository.toggleBookmark("course-101", true)
        courseRepository.toggleCourseDownload("course-101", true)
        courseRepository.toggleLessonDownload("les-1", true)
        courseRepository.toggleLessonCompletion("les-1", "course-101", true)

        val midCourse = courseRepository.allCourses.first().single()
        assertTrue(midCourse.isEnrolled)
        assertTrue(midCourse.isBookmarked)
        assertTrue(midCourse.isDownloaded)
        assertEquals(0.5f, midCourse.progressPercent, 0.001f)
        assertEquals(1, courseRepository.downloadedLessons.first().size)

        courseRepository.updateQuizPassed("les-2", "course-101", true)
        val completedCourse = courseRepository.allCourses.first().single()
        assertEquals(1.0f, completedCourse.progressPercent, 0.001f)

        val pendingTypes = db.syncQueueDao().getPendingSyncItems().first().map { it.actionType }
        assertTrue(pendingTypes.containsAll(listOf("TOGGLE_ENROLLMENT", "TOGGLE_BOOKMARK", "LESSON_COMPLETED", "QUIZ_PASSED")))
    }

    @Test
    fun `courses screen filters and search update callbacks`() {
        var selectedCategory = CourseCategory.ALL
        var query = ""

        composeRule.setContent {
            MaterialTheme {
                var cat by remember { mutableStateOf(selectedCategory) }
                var q by remember { mutableStateOf(query) }
                CoursesScreen(
                    courses = listOf(sampleCourse()),
                    selectedCategory = cat,
                    searchQuery = q,
                    onCategorySelect = {
                        cat = it
                        selectedCategory = it
                    },
                    onSearchQueryChange = {
                        q = it
                        query = it
                    },
                    onCourseClick = {},
                    onToggleBookmark = { _, _ -> },
                    onToggleDownload = { _, _ -> },
                    isArabic = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("course_search_input").assertIsDisplayed().performTextInput("Algebra")
        composeRule.onNodeWithTag("filter_chip_MATH").performClick()
        composeRule.onNodeWithTag("filter_bookmarked_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_downloaded_chip").assertIsDisplayed()
        composeRule.waitForIdle()

        assertEquals("Algebra", query)
        assertEquals(CourseCategory.MATH, selectedCategory)
    }

    @Test
    fun `course detail screen triggers enrollment, bookmark, download, quiz, and lesson navigation`() {
        var enrolledToggled: Boolean? = null
        var bookmarkedToggled: Boolean? = null
        var downloadToggled: Boolean? = null
        var clickedLessonId: String? = null
        var quizOpened = false

        composeRule.setContent {
            MaterialTheme {
                CourseDetailScreen(
                    course = sampleCourse(isEnrolled = false),
                    lessons = sampleLessons(),
                    onBack = {},
                    onLessonClick = { clickedLessonId = it },
                    onQuizClick = { quizOpened = true },
                    onToggleEnrollment = { _, enrolled -> enrolledToggled = enrolled },
                    onToggleBookmark = { _, bookmarked -> bookmarkedToggled = bookmarked },
                    onToggleDownload = { _, downloaded -> downloadToggled = downloaded },
                    isArabic = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("course_detail_bookmark_button").performClick()
        composeRule.onNodeWithTag("course_detail_download_button").performClick()
        composeRule.onNodeWithTag("enroll_now_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("take_quiz_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("lesson_item_l1").performScrollTo().performClick()
        composeRule.waitForIdle()

        // CourseDetailScreen passes the current state to toggle callbacks (ViewModel inverts it).
        assertEquals(false, bookmarkedToggled)
        assertEquals(false, downloadToggled)
        assertEquals(false, enrolledToggled)
        assertTrue(quizOpened)
        assertEquals("l1", clickedLessonId)
    }

    @Test
    fun `lesson player completes lesson, hands off prompt to AI tutor, and gates quiz-locked lessons`() {
        var completed: Boolean? = null
        var aiPrompt: String? = null
        var nextClicked = false

        composeRule.setContent {
            MaterialTheme {
                LessonPlayerScreen(
                    lesson = sampleLessons().first(),
                    onBack = {},
                    onToggleComplete = { completed = it },
                    onAskAiAboutLesson = { aiPrompt = it },
                    onNextLesson = { nextClicked = true },
                    hasNextLesson = true,
                    isArabic = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("complete_lesson_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("next_lesson_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_summary_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(true, completed)
        assertTrue(nextClicked)
        assertNotNull(aiPrompt)
        assertTrue(aiPrompt!!.contains("Linear Equations"))
    }

    @Test
    fun `lesson player gates completion until quiz is passed`() {
        var quizStarted = false
        composeRule.setContent {
            MaterialTheme {
                LessonPlayerScreen(
                    lesson = sampleLessons()[1], // hasQuiz = true, isQuizPassed = false
                    onBack = {},
                    onToggleComplete = {},
                    onAskAiAboutLesson = {},
                    onStartQuiz = { quizStarted = true },
                    hasNextLesson = false,
                    isArabic = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("complete_lesson_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("start_lesson_quiz_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(quizStarted)
    }

    @Test
    fun `ai repository maps proxy errors and sends only explicitly approved lesson review`() = runBlocking {
        val owner = TutorOwner("learner", "session", "school")
        val request = ExerciseRequest(owner, false, StudyLevel.PRIMARY, "lesson-1")
        var captured: NetworkAiGenerateRequest? = null
        val liveApi = fakeApiService { body, session ->
            captured = body
            assertEquals("session", session.id)
            Response.success(NetworkAiGenerateResponse(
                text = "Which word is missing?", model = "rtiqa-lesson-v1",
                isServerProcessed = true, expected = "fraction", hint = "Part of a whole"
            ))
        }
        suspend fun exercise(api: RtiqaApiService) =
            fetchTutorExercise(request, { api }, { true }, { true })
        val result = exercise(liveApi)
        assertTrue("Approved school exercise should be available; issue=${result.issue}", result.cloud)
        assertNotNull(result.reply)
        assertEquals("fraction", result.reply!!.practice!!.expected)
        val sent = checkNotNull(captured)
        assertEquals("LESSON_REVIEW_V1", sent.prompt)
        assertEquals("PRIMARY", sent.level)
        assertEquals("lesson-1", sent.lessonId)
        assertTrue(sent.shareWithTutor)
        assertTrue(sent.history.isEmpty())
        assertEquals(null, sent.imageJpeg)
        assertFalse(sent.isArabic)

        val jsonType = "application/json".toMediaType()
        for ((status, reason) in listOf(
            403 to TutorIssue.UNAVAILABLE, 401 to TutorIssue.SIGN_IN,
            429 to TutorIssue.LIMIT, 422 to TutorIssue.BLOCKED,
            400 to TutorIssue.INVALID, 503 to TutorIssue.UNAVAILABLE
        )) {
            val denied = exercise(fakeApiService { _, _ ->
                Response.error(status, "{}".toResponseBody(jsonType))
            })
            assertEquals("HTTP $status must map to the correct tutor issue", reason, denied.issue)
            assertFalse(denied.cloud)
            assertEquals(null, denied.reply)
        }
        val offline = exercise(fakeApiService { _, _ -> throw IOException("No network") })
        assertEquals("A suspend transport IOException must be classified as offline",
            TutorIssue.OFFLINE, offline.issue)
        assertFalse(offline.cloud)
        assertEquals(null, offline.reply)
        val olderServer = exercise(fakeApiService(TutorAvailability(true, false)) { _, _ ->
            throw AssertionError("Unapproved provider must not receive a lesson")
        })
        assertEquals(TutorIssue.UNAVAILABLE, olderServer.issue)
        val unverified = exercise(fakeApiService { _, _ ->
            Response.success(NetworkAiGenerateResponse("Unverified", "gemini-test", true))
        })
        assertEquals(TutorIssue.UNAVAILABLE, unverified.issue)
        val signedOut = fetchTutorExercise(request.copy(owner = TutorOwner(null, null, null)),
            { throw AssertionError("No call allowed without school session") }, { true }, { false })
        assertEquals(TutorIssue.SIGN_IN, signedOut.issue)
    }

    @Test
    fun `ai tutor screen keeps free text on device and renders school quota warning`() {
        val gateway = TutorFlowTest.Gateway()
        val vm = AiTutorViewModel(Dispatchers.Main.immediate)
        val owner = TutorOwner("learner", "session", "school")
        composeRule.runOnUiThread {
            vm.bind(gateway, owner)
            vm.selectLesson(StudyLesson("lesson-1", "Fractions", "A fraction is part of a whole."))
        }
        composeRule.setContent {
            MaterialTheme { AiTutorScreen(vm.state.collectAsState().value, vm, false, true) }
        }
        composeRule.runOnIdle { gateway.failure = TutorIssue.LIMIT }
        composeRule.onNodeWithTag("tutor_server").performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(gateway.requests.isEmpty()) }
        composeRule.onNodeWithText("Get exercise").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.state.value.issue == TutorIssue.LIMIT
        }
        composeRule.onNodeWithTag("ai_error_message").assertIsDisplayed()
            .assertTextContains("You reached your usage limit", substring = true)
        composeRule.runOnIdle {
            assertEquals(ExerciseRequest(owner, false, StudyLevel.STANDARD, "lesson-1"), gateway.requests.single())
            assertTrue(vm.state.value.turns.isEmpty())
        }
        composeRule.onNodeWithTag("ai_send_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("ai_chat_input").performTextInput("Explain fractions")
        composeRule.onNodeWithTag("ai_send_button").assertIsEnabled().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.state.value.turns.isNotEmpty()
        }
        composeRule.runOnIdle {
            assertEquals("Explain fractions", vm.state.value.turns.single().question)
            assertFalse(vm.state.value.turns.single().cloud)
            assertEquals(1, gateway.requests.size)
        }
    }
}
