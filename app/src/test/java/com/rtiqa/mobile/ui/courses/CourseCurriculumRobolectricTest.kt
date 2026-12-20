package com.rtiqa.mobile.ui.courses

import android.content.Context
import androidx.compose.material3.MaterialTheme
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
import com.rtiqa.mobile.data.local.RtiqaDatabase
import com.rtiqa.mobile.data.local.entity.CourseEntity
import com.rtiqa.mobile.data.local.entity.LessonEntity
import com.rtiqa.mobile.data.repository.CourseRepository
import com.rtiqa.mobile.domain.model.Course
import com.rtiqa.mobile.domain.model.CourseCategory
import com.rtiqa.mobile.domain.model.Lesson
import com.rtiqa.mobile.ui.screens.CourseDetailScreen
import com.rtiqa.mobile.ui.screens.CoursesScreen
import com.rtiqa.mobile.ui.screens.LessonPlayerScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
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
}
