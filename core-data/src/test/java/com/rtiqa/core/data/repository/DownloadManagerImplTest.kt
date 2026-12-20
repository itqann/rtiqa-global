package com.rtiqa.core.data.repository

import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.LessonDao
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.LessonEntity
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.api.NetworkCourseDto
import com.rtiqa.core.network.api.NetworkLessonDto
import com.rtiqa.core.network.api.RtiqaApiService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy

class DownloadManagerImplTest {

    private class FakeCourseDao(initial: List<CourseEntity> = emptyList()) : CourseDao {
        val courses = initial.associateBy { it.id }.toMutableMap()

        override fun getAllCourses() = flowOf(courses.values.toList())
        override fun getCoursesForSchool(schoolId: String) = flowOf(courses.values.filter { it.schoolId == schoolId })
        override suspend fun getAllCoursesList() = courses.values.toList()
        override fun getCourseById(id: String) = flowOf(courses[id])
        override suspend fun insertCourse(course: CourseEntity) { courses[course.id] = course }
        override suspend fun insertCourses(courses: List<CourseEntity>) { courses.forEach { this.courses[it.id] = it } }
        override suspend fun deleteCourseById(id: String) { courses.remove(id) }
        override suspend fun updateEnrollmentStatus(id: String, isEnrolled: Boolean) {
            courses[id]?.let { courses[id] = it.copy(isEnrolled = isEnrolled) }
        }
        override suspend fun updateBookmarkStatus(id: String, isBookmarked: Boolean) {
            courses[id]?.let { courses[id] = it.copy(isBookmarked = isBookmarked) }
        }
        override suspend fun updateDownloadStatus(id: String, isDownloaded: Boolean) {
            courses[id]?.let { courses[id] = it.copy(isDownloaded = isDownloaded) }
        }
        override suspend fun updateCourseProgress(id: String, progressPercent: Float) {
            courses[id]?.let { courses[id] = it.copy(progressPercent = progressPercent) }
        }
    }

    private class FakeLessonDao : LessonDao {
        val lessons = mutableMapOf<String, LessonEntity>()

        override fun getLessonsForCourse(courseId: String) = flowOf(lessons.values.filter { it.courseId == courseId })
        override suspend fun getLessonsForCourseList(courseId: String) = lessons.values.filter { it.courseId == courseId }
        override suspend fun getLessonById(id: String) = lessons[id]
        override fun observeLessonById(id: String) = flowOf(lessons[id])
        override fun getNextLessonEntity(courseId: String, currentLessonId: String) = flowOf<LessonEntity?>(null)
        override suspend fun insertLesson(lesson: LessonEntity) { lessons[lesson.id] = lesson }
        override suspend fun insertLessons(lessons: List<LessonEntity>) { lessons.forEach { this.lessons[it.id] = it } }
        override suspend fun deleteLessonsForCourse(courseId: String) {
            lessons.entries.removeAll { it.value.courseId == courseId }
        }
        override suspend fun updateLessonCompletion(id: String, isCompleted: Boolean) {
            lessons[id]?.let { lessons[id] = it.copy(isCompleted = isCompleted) }
        }
        override suspend fun getTotalLessonsCount(courseId: String) = lessons.values.count { it.courseId == courseId }
        override suspend fun getCompletedLessonsCount(courseId: String) = lessons.values.count { it.courseId == courseId && it.isCompleted }
    }

    private fun fakeApi(
        courseResponse: Response<NetworkCourseDto>,
        lessonsResponse: Response<List<NetworkLessonDto>>
    ): RtiqaApiService = Proxy.newProxyInstance(
        RtiqaApiService::class.java.classLoader,
        arrayOf(RtiqaApiService::class.java)
    ) { _, method, _ ->
        when (method.name) {
            "getCourse" -> courseResponse
            "getCourseLessons" -> lessonsResponse
            else -> throw UnsupportedOperationException("Unexpected call: ${method.name}")
        }
    } as RtiqaApiService

    @Test
    fun downloadCourse_fetchesMetadataAndLessonsIntoRoomAndReportsComplete() = runTest {
        val courseDao = FakeCourseDao()
        val lessonDao = FakeLessonDao()
        val courseDto = NetworkCourseDto(
            id = "c1",
            title = "الجبر",
            description = "مقدمة في الجبر",
            category = "Math",
            difficulty = "مبتدئ",
            totalModules = 2,
            completedModules = 0,
            progressPercent = 0f,
            programType = "SCHOOL",
            countryCode = "SA",
            licenseType = "CC-BY-4.0",
            verificationStatus = "VERIFIED",
            isOfflineDownloadable = true
        )
        val lessonDtos = listOf(
            NetworkLessonDto(
                id = "l1",
                courseId = "c1",
                title = "المعادلات",
                content = "شرح الدرس",
                moduleOrder = 1,
                interactivePayloadJson = """{"summary_ar":"ملخص"}""",
                licenseType = "CC-BY-4.0"
            ),
            NetworkLessonDto(
                id = "l2",
                courseId = "c1",
                title = "المتباينات",
                content = "شرح المتباينات",
                moduleOrder = 2
            )
        )
        val manager = DownloadManagerImpl(
            courseDao = courseDao,
            lessonDao = lessonDao,
            apiService = fakeApi(Response.success(courseDto), Response.success(lessonDtos))
        )

        val result = manager.downloadCourse("c1")
        assertTrue(result is RtiqaResult.Success)
        assertEquals(1f, manager.observeCourseDownloadProgress("c1").first(), 0.001f)
        assertTrue(courseDao.courses["c1"]!!.isDownloaded)
        assertEquals("CC-BY-4.0", courseDao.courses["c1"]!!.licenseType)
        assertEquals(2, lessonDao.lessons.size)
        assertEquals("""{"summary_ar":"ملخص"}""", lessonDao.lessons["l1"]!!.interactivePayloadJson)

        val deleteResult = manager.deleteCourseDownload("c1")
        assertTrue(deleteResult is RtiqaResult.Success)
        assertFalse(courseDao.courses["c1"]!!.isDownloaded)
        assertEquals(0f, manager.observeCourseDownloadProgress("c1").first(), 0.001f)
    }

    @Test
    fun downloadCourse_rejectsNonDownloadableCourse() = runTest {
        val courseDao = FakeCourseDao(
            listOf(
                CourseEntity(
                    id = "c_locked",
                    title = "Locked",
                    description = "",
                    category = "Math",
                    totalLessons = 1,
                    durationMinutes = 30,
                    iconUrl = null,
                    isDownloaded = false,
                    progressPercent = 0f,
                    isOfflineDownloadable = false
                )
            )
        )
        val manager = DownloadManagerImpl(courseDao = courseDao, lessonDao = FakeLessonDao())
        val result = manager.downloadCourse("c_locked")
        assertTrue(result is RtiqaResult.Error)
        assertFalse(courseDao.courses["c_locked"]!!.isDownloaded)
    }

    @Test
    fun downloadCourse_failsHonestlyOnHttpErrorWithoutFakeSuccess() = runTest {
        val courseDao = FakeCourseDao()
        val lessonDao = FakeLessonDao()
        val errorResp = Response.error<NetworkCourseDto>(
            500,
            "server error".toResponseBody("text/plain".toMediaType())
        )
        val manager = DownloadManagerImpl(
            courseDao = courseDao,
            lessonDao = lessonDao,
            apiService = fakeApi(errorResp, Response.success(emptyList()))
        )

        val result = manager.downloadCourse("c_err")
        assertTrue(result is RtiqaResult.Error)
        assertEquals(0f, manager.observeCourseDownloadProgress("c_err").first(), 0.001f)
        assertTrue(courseDao.courses.isEmpty())
    }

    @Test
    fun downloadCourse_failsHonestlyWhenOfflineWithNoCachedLessons() = runTest {
        val courseDao = FakeCourseDao(
            listOf(
                CourseEntity("c_empty", "Empty", "", "Math", 0, 10, null, false, 0f)
            )
        )
        val manager = DownloadManagerImpl(courseDao = courseDao, lessonDao = FakeLessonDao(), apiService = null)
        val result = manager.downloadCourse("c_empty")
        assertTrue(result is RtiqaResult.Error)
        assertFalse(courseDao.courses["c_empty"]!!.isDownloaded)
    }
}
