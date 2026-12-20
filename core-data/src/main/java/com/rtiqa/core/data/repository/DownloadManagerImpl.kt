package com.rtiqa.core.data.repository

import com.rtiqa.core.data.mapper.toEntity
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.LessonDao
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.repository.DownloadManagerContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.api.RtiqaApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Real offline content download manager: fetches course metadata and all lessons
 * (including bilingual text, interactive JSON payloads, and OER attribution) from
 * the backend and persists them into Room for reliable offline learning.
 */
class DownloadManagerImpl(
    private val courseDao: CourseDao,
    private val lessonDao: LessonDao? = null,
    private val apiService: RtiqaApiService? = null
) : DownloadManagerContract {

    private val progressFlows = ConcurrentHashMap<String, MutableStateFlow<Float>>()

    override fun observeCourseDownloadProgress(courseId: String): Flow<Float> {
        return progressFlows.getOrPut(courseId) { MutableStateFlow(0f) }.asStateFlow()
    }

    override suspend fun downloadCourse(courseId: String): RtiqaResult<Unit> {
        val progressState = progressFlows.getOrPut(courseId) { MutableStateFlow(0f) }
        return try {
            progressState.value = 0.05f
            val existingCourse = courseDao.getCourseById(courseId).firstOrNull()
            if (existingCourse != null && !existingCourse.isOfflineDownloadable) {
                progressState.value = 0f
                return RtiqaResult.Error(
                    RtiqaError.ValidationError(listOf("Course is not enabled for offline download"))
                )
            }

            if (apiService != null) {
                val courseResp = apiService.getCourse(courseId)
                if (!courseResp.isSuccessful) {
                    progressState.value = 0f
                    return RtiqaResult.Error(
                        RtiqaError.NetworkError(
                            "Failed to download course metadata (HTTP ${courseResp.code()})",
                            statusCode = courseResp.code()
                        )
                    )
                }
                val courseDto = courseResp.body()
                    ?: return RtiqaResult.Error(RtiqaError.NetworkError("Empty course response")).also {
                        progressState.value = 0f
                    }
                progressState.value = 0.30f

                val lessonsResp = apiService.getCourseLessons(courseId)
                if (!lessonsResp.isSuccessful) {
                    progressState.value = 0f
                    return RtiqaResult.Error(
                        RtiqaError.NetworkError(
                            "Failed to download course lessons (HTTP ${lessonsResp.code()})",
                            statusCode = lessonsResp.code()
                        )
                    )
                }
                val lessonDtos = lessonsResp.body().orEmpty()
                progressState.value = 0.60f

                val lDao = lessonDao
                if (lDao != null && lessonDtos.isNotEmpty()) {
                    val existingLessons = lDao.getLessonsForCourseList(courseId).associateBy { it.id }
                    val entities = lessonDtos.mapIndexed { idx, dto ->
                        val prev = existingLessons[dto.id]
                        progressState.value = 0.60f + (0.30f * (idx + 1).toFloat() / lessonDtos.size.toFloat())
                        dto.toEntity(
                            existingSchoolId = prev?.schoolId ?: existingCourse?.schoolId,
                            existingCompleted = prev?.isCompleted ?: false,
                            existingAudioUrl = prev?.audioUrl
                        )
                    }
                    lDao.insertLessons(entities)
                }

                val savedEntity = courseDto.toEntity(
                    existingSchoolId = existingCourse?.schoolId,
                    existingDownloaded = true,
                    existingEnrolled = existingCourse?.isEnrolled ?: false,
                    existingDurationMinutes = existingCourse?.durationMinutes ?: 0
                )
                courseDao.insertCourse(savedEntity)
                progressState.value = 1f
                RtiqaResult.Success(Unit)
            } else {
                // Offline/local-only verification: only mark downloaded if cached content actually exists
                val cachedLessons = lessonDao?.getLessonsForCourseList(courseId).orEmpty()
                if (existingCourse == null || (lessonDao != null && cachedLessons.isEmpty())) {
                    progressState.value = 0f
                    return RtiqaResult.Error(
                        RtiqaError.DatabaseError("No cached lessons available for offline download.")
                    )
                }
                courseDao.insertCourse(existingCourse.copy(isDownloaded = true))
                progressState.value = 1f
                RtiqaResult.Success(Unit)
            }
        } catch (e: CancellationException) {
            progressState.value = 0f
            throw e
        } catch (e: Exception) {
            progressState.value = 0f
            RtiqaResult.Error(RtiqaError.NetworkError("Failed to download course package: ${e.message}", cause = e))
        }
    }

    override suspend fun deleteCourseDownload(courseId: String): RtiqaResult<Unit> {
        return try {
            progressFlows[courseId]?.value = 0f
            val entity = courseDao.getCourseById(courseId).firstOrNull()
            if (entity != null) {
                courseDao.insertCourse(entity.copy(isDownloaded = false))
            }
            RtiqaResult.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.DatabaseError("Failed to remove downloaded course package.", e))
        }
    }
}
