package com.rtiqa.core.data.repository

import com.rtiqa.core.data.sync.OfflineSyncManager
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.LessonDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.LessonEntity
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.domain.model.CourseFilters
import com.rtiqa.core.domain.repository.OfflineSyncContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import com.rtiqa.core.logging.RtiqaLogger
import com.rtiqa.core.network.api.NetworkCourseDto
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.session.RestSessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

class CourseSyncFixesTest {

    @Before
    fun setUp() {
        RtiqaLog.initialize(object : RtiqaLogger {
            override fun d(tag: String, message: String) {}
            override fun i(tag: String, message: String) {}
            override fun w(tag: String, message: String, throwable: Throwable?) {}
            override fun e(tag: String, message: String, throwable: Throwable?) {}
        })
    }

    private class FakeCourseDao(initial: List<CourseEntity> = emptyList()) : CourseDao {
        val map = initial.associateBy { it.id }.toMutableMap()
        override fun getAllCourses(): Flow<List<CourseEntity>> = flowOf(map.values.toList())
        override fun getCoursesForSchool(schoolId: String): Flow<List<CourseEntity>> =
            flowOf(map.values.filter { it.schoolId == schoolId })
        override suspend fun getAllCoursesList(): List<CourseEntity> = map.values.toList()
        override fun getCourseById(id: String): Flow<CourseEntity?> = flowOf(map[id])
        override suspend fun insertCourse(course: CourseEntity) { map[course.id] = course }
        override suspend fun insertCourses(courses: List<CourseEntity>) { courses.forEach { map[it.id] = it } }
        override suspend fun deleteCourseById(id: String) { map.remove(id) }
        override suspend fun updateEnrollmentStatus(id: String, isEnrolled: Boolean) {
            map[id]?.let { map[id] = it.copy(isEnrolled = isEnrolled) }
        }
        override suspend fun updateBookmarkStatus(id: String, isBookmarked: Boolean) {
            map[id]?.let { map[id] = it.copy(isBookmarked = isBookmarked) }
        }
        override suspend fun updateDownloadStatus(id: String, isDownloaded: Boolean) {
            map[id]?.let { map[id] = it.copy(isDownloaded = isDownloaded) }
        }
        override suspend fun updateCourseProgress(id: String, progressPercent: Float) {
            map[id]?.let { map[id] = it.copy(progressPercent = progressPercent) }
        }
    }

    private class FakeLessonDao(initial: List<LessonEntity> = emptyList()) : LessonDao {
        val map = initial.associateBy { it.id }.toMutableMap()
        override fun getLessonsForCourse(courseId: String) = flowOf(map.values.filter { it.courseId == courseId })
        override suspend fun getLessonsForCourseList(courseId: String) = map.values.filter { it.courseId == courseId }
        override suspend fun getLessonById(id: String) = map[id]
        override fun observeLessonById(id: String) = flowOf(map[id])
        override fun getNextLessonEntity(courseId: String, currentLessonId: String) = flowOf<LessonEntity?>(null)
        override suspend fun insertLesson(lesson: LessonEntity) { map[lesson.id] = lesson }
        override suspend fun insertLessons(lessons: List<LessonEntity>) { lessons.forEach { map[it.id] = it } }
        override suspend fun deleteLessonsForCourse(courseId: String) {
            map.entries.removeAll { it.value.courseId == courseId }
        }
        override suspend fun updateLessonCompletion(id: String, isCompleted: Boolean) {
            map[id]?.let { map[id] = it.copy(isCompleted = isCompleted) }
        }
        override suspend fun getTotalLessonsCount(courseId: String) = map.values.count { it.courseId == courseId }
        override suspend fun getCompletedLessonsCount(courseId: String) =
            map.values.count { it.courseId == courseId && it.isCompleted }
    }

    private class FakeSyncDao : SyncDao {
        val items = mutableListOf<SyncQueueEntity>()
        override fun getAllPendingSyncItems(userId: String, sessionId: String) = flowOf(items.toList())
        override suspend fun getPendingSyncItemsList(userId: String, sessionId: String) = items.toList()
        override suspend fun insertSyncItem(item: SyncQueueEntity) { items.add(item) }
        override suspend fun deleteSyncItem(id: String) { items.removeAll { it.id == id } }
        override suspend fun clearAll() { items.clear() }
    }

    private class RecordingOfflineSync : OfflineSyncContract {
        val enqueued = mutableListOf<Pair<String, String>>()
        override suspend fun syncRemoteCourses(): RtiqaResult<Unit> = RtiqaResult.Success(Unit)
        override suspend fun enqueueOfflineAction(actionType: String, payloadJson: String): RtiqaResult<Unit> {
            enqueued.add(actionType to payloadJson)
            return RtiqaResult.Success(Unit)
        }
        override fun observePendingSyncCount(): Flow<Int> = flowOf(enqueued.size)
    }

    private fun apiProxy(handler: (String, Array<out Any?>?) -> Any?): RtiqaApiService = Proxy.newProxyInstance(
        RtiqaApiService::class.java.classLoader,
        arrayOf(RtiqaApiService::class.java)
    ) { _, method, args -> handler(method.name, args) } as RtiqaApiService

    private fun failSuspendWithIo(args: Array<out Any?>?): Any {
        @Suppress("UNCHECKED_CAST")
        val cont = args!!.last() as Continuation<Any?>
        cont.resumeWith(Result.failure(IOException("offline")))
        return COROUTINE_SUSPENDED
    }

    @Test
    fun syncRemoteCourses_preservesOfflineDownloadSchoolEnrolledAndDuration() = runTest {
        val existing = CourseEntity(
            id = "c1",
            title = "Math",
            description = "Old",
            category = "Math",
            totalLessons = 2,
            durationMinutes = 90,
            iconUrl = null,
            isEnrolled = true,
            progressPercent = 0.5f,
            schoolId = "org-42",
            isDownloaded = true
        )
        val dao = FakeCourseDao(listOf(existing))
        val remoteDto = NetworkCourseDto(
            id = "c1",
            title = "Math Updated",
            description = "New",
            category = "Math",
            difficulty = "مبتدئ",
            totalModules = 2,
            completedModules = 1,
            progressPercent = 0.5f,
            durationMinutes = 0,
            isEnrolled = false
        )
        val api = apiProxy { name, _ ->
            when (name) {
                "getCourses" -> Response.success(listOf(remoteDto))
                else -> throw UnsupportedOperationException(name)
            }
        }
        val manager = OfflineSyncManager(
            apiService = api,
            courseDao = dao,
            syncDao = FakeSyncDao(),
            syncMutex = Mutex(),
            sessionStore = object : RestSessionStore {
                override fun saveSession(token: String, organizationId: String?) {}
                override fun getSessionToken(): String? = null
                override fun getActiveOrganizationId(): String? = null
                override fun updateActiveOrganizationId(organizationId: String?) {}
                override fun generateAndSaveSessionId(): String = "sid"
                override fun getSessionId(): String? = null
                override fun clearSession() {}
            }
        )

        val result = manager.syncRemoteCourses()
        assertTrue(result is RtiqaResult.Success)
        val saved = dao.map["c1"]!!
        assertEquals("Math Updated", saved.title)
        assertTrue(saved.isDownloaded)
        assertTrue(saved.isEnrolled)
        assertEquals("org-42", saved.schoolId)
        assertEquals(90, saved.durationMinutes)
    }

    @Test
    fun toggleBookmark_rollsBackLocalStateOn404Rejection() = runTest {
        val dao = FakeCourseDao(
            listOf(
                CourseEntity("c1", "Physics", "Desc", "Science", 3, 60, null, false, 0f, isBookmarked = false)
            )
        )
        val api = apiProxy { name, _ ->
            when (name) {
                "toggleCourseBookmark" -> Response.error<Any>(
                    404,
                    """{"message":"Not found"}""".toResponseBody("application/json".toMediaType())
                )
                else -> throw UnsupportedOperationException(name)
            }
        }
        val repo = CourseRepositoryImpl(dao, FakeLessonDao(), apiService = api)

        val res = repo.toggleBookmark("c1", true)
        assertTrue(res is RtiqaResult.Error)
        assertFalse(dao.map["c1"]!!.isBookmarked)
    }

    @Test
    fun markLessonCompleted_savesLocallyAndEnqueuesOnIOException() = runTest {
        val courseDao = FakeCourseDao(
            listOf(CourseEntity("c1", "Chem", "Desc", "Science", 2, 40, null, true, 0f))
        )
        val lessonDao = FakeLessonDao(
            listOf(
                LessonEntity("l1", "c1", "L1", "C1", 1, false, null),
                LessonEntity("l2", "c1", "L2", "C2", 2, false, null)
            )
        )
        val offlineSync = RecordingOfflineSync()
        val api = apiProxy { name, args ->
            when (name) {
                "completeLesson" -> failSuspendWithIo(args)
                else -> throw UnsupportedOperationException(name)
            }
        }
        val repo = CourseRepositoryImpl(courseDao, lessonDao, apiService = api, offlineSyncManager = offlineSync)

        val res = repo.markLessonCompleted("l1", "c1")
        assertTrue(res is RtiqaResult.Success)
        assertTrue(lessonDao.map["l1"]!!.isCompleted)
        assertEquals(0.5f, courseDao.map["c1"]!!.progressPercent, 0.001f)
        assertEquals(1, offlineSync.enqueued.size)
        assertEquals("LESSON_PROGRESS_UPDATE", offlineSync.enqueued.first().first)
        assertTrue(offlineSync.enqueued.first().second.contains("\"progress\":1.0"))
    }

    @Test
    fun learningResume_fallsBackToLocalCacheWhenOffline() = runTest {
        val courseDao = FakeCourseDao(
            listOf(CourseEntity("c1", "Algebra", "Desc", "Math", 2, 40, null, true, 0.5f))
        )
        val lessonDao = FakeLessonDao(
            listOf(LessonEntity("l1", "c1", "Linear Eq", "Content", 1, false, null))
        )
        val api = apiProxy { _, args -> failSuspendWithIo(args) }
        val repo = CourseRepositoryImpl(courseDao, lessonDao, apiService = api)

        val saveRes = repo.saveLearningResume("c1", "l1", 125)
        assertTrue(saveRes is RtiqaResult.Success)

        val resume = repo.getLearningResume("c1")
        assertNotNull(resume)
        assertEquals("l1", resume!!.lastLessonId)
        assertEquals(125, resume.lastPositionSeconds)
        assertEquals("Linear Eq", resume.lastLessonTitle)
    }

    @Test
    fun fetchFilteredCourses_filtersAllGlobalDimensionsOffline() = runTest {
        val match = CourseEntity(
            id = "c1", title = "Arabic Grade 10", description = "Desc", category = "Math",
            totalLessons = 3, durationMinutes = 60, iconUrl = null, isEnrolled = false, progressPercent = 0f,
            schoolId = null, isDownloaded = false,
            programType = "SCHOOL", countryCode = "SA", educationSystem = "SA_MOE",
            stage = "SECONDARY", gradeLevel = "G10", semester = "SEM1", languageCode = "ar"
        )
        val otherSemester = match.copy(id = "c2", semester = "SEM2")
        val otherLang = match.copy(id = "c3", languageCode = "en")
        val otherSystem = match.copy(id = "c4", educationSystem = "IB")
        val dao = FakeCourseDao(listOf(match, otherSemester, otherLang, otherSystem))
        val repo = CourseRepositoryImpl(dao, FakeLessonDao(), apiService = null)

        val result = repo.fetchFilteredCourses(
            CourseFilters(
                programType = "SCHOOL",
                countryCode = "SA",
                educationSystem = "SA_MOE",
                stage = "SECONDARY",
                gradeLevel = "G10",
                semester = "SEM1",
                language = "ar"
            )
        )
        assertTrue(result is RtiqaResult.Success)
        val items = (result as RtiqaResult.Success).data
        assertEquals(1, items.size)
        assertEquals("c1", items.first().id)
    }
}
