package com.rtiqa.core.data.repository

import com.rtiqa.core.domain.repository.RemoteSyncDataSource
import com.rtiqa.core.data.mapper.toDomain
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.LessonDao
import com.rtiqa.core.domain.model.Course
import com.rtiqa.core.domain.model.Lesson
import com.rtiqa.core.domain.model.PageRequest
import com.rtiqa.core.domain.model.PagedData
import com.rtiqa.core.domain.repository.CourseRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

import com.rtiqa.core.data.mapper.toEntity

import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.LessonEntity
import com.rtiqa.core.network.api.LessonProgressRequestDto
import com.rtiqa.core.data.sync.QueuedLesson
import com.rtiqa.core.network.api.NetworkCourseDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CourseRepositoryImpl(
    private val courseDao: CourseDao,
    private val lessonDao: LessonDao,
    private val apiService: com.rtiqa.core.network.api.RtiqaApiService? = null,
    private val remoteSyncDataSource: RemoteSyncDataSource? = null,
    private val currentUserIdProvider: (suspend () -> String?)? = null,
    private val offlineSyncManager: com.rtiqa.core.domain.repository.OfflineSyncContract? = null
) : CourseRepositoryContract {

    private val resumeCache = java.util.concurrent.ConcurrentHashMap<String, com.rtiqa.core.domain.model.LearningResume>()

    private suspend fun saveNetworkCoursesToDatabase(dtos: List<NetworkCourseDto>) {
        val existingCourses = courseDao.getAllCoursesList().associateBy { it.id }
        val entities = dtos.map { dto ->
            val existing = existingCourses[dto.id]
            dto.toEntity(
                existingSchoolId = existing?.schoolId,
                existingDownloaded = existing?.isDownloaded ?: false,
                existingEnrolled = existing?.isEnrolled ?: false,
                existingDurationMinutes = existing?.durationMinutes ?: 0
            )
        }
        courseDao.insertCourses(entities)
    }

    private suspend fun markLessonCompletedLocally(lessonId: String) {
        val lesson = lessonDao.getLessonById(lessonId)
        if (lesson != null) {
            lessonDao.insertLesson(lesson.copy(isCompleted = true))
        }
    }

    private fun refreshRemoteCourses(category: String? = null) {
        val service = apiService ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val catParam = if (category.isNullOrBlank() || category == "الكل") null else category
                val response = service.getCourses(catParam)
                if (response.isSuccessful) {
                    saveNetworkCoursesToDatabase(response.body().orEmpty())
                }
            } catch (e: Exception) {
                // Ignore network error to keep local offline cache
            }
        }
    }

    private fun refreshRemoteCourse(courseId: String) {
        val service = apiService ?: return
        if (courseId.isBlank()) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val response = service.getCourse(courseId)
                if (response.isSuccessful) {
                    response.body()?.let { dto ->
                        saveNetworkCoursesToDatabase(listOf(dto))
                    }
                }
            } catch (e: Exception) {
                // Ignore network error to keep local offline cache
            }
        }
    }

    private fun refreshRemoteLessons(courseId: String) {
        val service = apiService ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val response = service.getCourseLessons(courseId)
                if (response.isSuccessful) {
                    val dtos = response.body().orEmpty()
                    val existingLessons = lessonDao.getLessonsForCourseList(courseId).associateBy { it.id }
                    val entities = dtos.map { dto ->
                        val existing = existingLessons[dto.id]
                        dto.toEntity(
                            existingSchoolId = existing?.schoolId,
                            existingCompleted = existing?.isCompleted ?: false,
                            existingAudioUrl = existing?.audioUrl
                        )
                    }
                    lessonDao.insertLessons(entities)
                }
            } catch (e: Exception) {
                // Ignore network error to keep local offline cache
            }
        }
    }

    private fun refreshRemoteLesson(courseId: String? = null, lessonId: String) {
        val service = apiService ?: return
        if (lessonId.isBlank()) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resolvedCourseId = courseId
                    ?: lessonDao.getLessonById(lessonId)?.courseId
                    ?: findCourseIdForLesson(lessonId)
                if (resolvedCourseId.isNullOrBlank()) return@launch

                val response = service.getLesson(courseId = resolvedCourseId, lessonId = lessonId)
                if (response.isSuccessful) {
                    val dto = response.body() ?: return@launch
                    val existing = lessonDao.getLessonById(lessonId)
                    lessonDao.insertLesson(
                        dto.toEntity(
                            existingSchoolId = existing?.schoolId,
                            existingCompleted = existing?.isCompleted ?: false,
                            existingAudioUrl = existing?.audioUrl
                        )
                    )
                }
            } catch (e: Exception) {
                // Ignore network error to keep local offline cache
            }
        }
    }

    private suspend fun findCourseIdForLesson(lessonId: String): String? {
        val courses = courseDao.getAllCoursesList()
        for (course in courses) {
            try {
                val resp = apiService?.getLesson(courseId = course.id, lessonId = lessonId)
                if (resp != null && resp.isSuccessful) {
                    val dto = resp.body()
                    if (dto != null) {
                        val existing = lessonDao.getLessonById(lessonId)
                        lessonDao.insertLesson(
                            dto.toEntity(
                                existingSchoolId = existing?.schoolId,
                                existingCompleted = existing?.isCompleted ?: false,
                                existingAudioUrl = existing?.audioUrl
                            )
                        )
                        return course.id
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    override fun getCourses(): Flow<List<Course>> {
        refreshRemoteCourses()
        return courseDao.getAllCourses().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getCoursesForSchool(schoolId: String): Flow<List<Course>> {
        return courseDao.getCoursesForSchool(schoolId).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getCourseById(courseId: String): Flow<Course?> {
        refreshRemoteCourse(courseId)
        return courseDao.getCourseById(courseId).map { it?.toDomain() }
    }

    override fun getLessonsForCourse(courseId: String): Flow<List<Lesson>> {
        refreshRemoteLessons(courseId)
        return lessonDao.getLessonsForCourse(courseId).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getLessonById(lessonId: String): Flow<Lesson?> {
        refreshRemoteLesson(courseId = null, lessonId = lessonId)
        return lessonDao.observeLessonById(lessonId).map { it?.toDomain() }
    }

    fun getLessonById(courseId: String, lessonId: String): Flow<Lesson?> {
        refreshRemoteLesson(courseId = courseId, lessonId = lessonId)
        return lessonDao.observeLessonById(lessonId).map { it?.toDomain() }
    }

    override fun getNextLesson(courseId: String, currentLessonId: String): Flow<Lesson?> {
        return lessonDao.getNextLessonEntity(courseId, currentLessonId).map { it?.toDomain() }
    }

    override fun getPagedCourses(request: PageRequest): Flow<PagedData<Course>> {
        refreshRemoteCourses(request.filterCategory)
        val filterCat = request.filterCategory
        val query = request.searchQuery
        return courseDao.getAllCourses().map { entities ->
            val domainList = entities.map { it.toDomain() }
                .filter { course ->
                    filterCat == null ||
                    filterCat.isBlank() ||
                    filterCat.equals("الكل", ignoreCase = true) ||
                    course.category.contains(filterCat, ignoreCase = true) ||
                    (filterCat.equals("AI", true) && (course.category.contains("ذكاء", true) || course.category.contains("AI", true))) ||
                    (filterCat.equals("Programming", true) && (course.category.contains("برمج", true) || course.category.contains("كوتلن", true))) ||
                    (filterCat.equals("ComputerScience", true) && (course.category.contains("حاسوب", true) || course.category.contains("حاسب", true) || course.category.contains("Computer", true))) ||
                    (filterCat.equals("Networking", true) && (course.category.contains("شبكات", true) || course.category.contains("Network", true))) ||
                    (filterCat.equals("Security", true) && (course.category.contains("أمن", true) || course.category.contains("Cyber", true)))
                }
                .filter { course ->
                    query == null ||
                    query.isBlank() ||
                    course.title.contains(query, ignoreCase = true) ||
                    course.description.contains(query, ignoreCase = true)
                }
            
            val totalItems = domainList.size
            val pageSize = request.pageSize.coerceAtLeast(1)
            val totalPages = (totalItems + pageSize - 1) / pageSize
            val startIndex = ((request.page - 1) * pageSize).coerceAtLeast(0)
            val pagedItems = if (startIndex < totalItems) {
                domainList.subList(startIndex, (startIndex + pageSize).coerceAtMost(totalItems))
            } else emptyList()

            PagedData(
                items = pagedItems,
                page = request.page,
                totalPages = totalPages,
                totalItems = totalItems,
                hasNextPage = request.page < totalPages
            )
        }
    }

    override suspend fun searchCourses(query: String): List<Course> {
        return courseDao.getAllCoursesList().map { it.toDomain() }
            .filter { it.title.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true) }
    }

    override suspend fun markLessonCompleted(lessonId: String, courseId: String): RtiqaResult<Unit> {
        return try {
            if (apiService != null) {
                try {
                    val response = apiService.completeLesson(courseId = courseId, lessonId = lessonId)
                    if (!response.isSuccessful) {
                        val code = response.code()
                        val errorMsg = response.errorBody()?.string() ?: response.message()
                        return when (code) {
                            401 -> RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.AuthError("Unauthorized: $errorMsg", errorCode = "401"))
                            403 -> RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.AuthError("Forbidden: $errorMsg", errorCode = "403"))
                            404 -> RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Lesson or course not found: $errorMsg", statusCode = 404))
                            else -> RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("HTTP $code: $errorMsg", statusCode = code))
                        }
                    }

                    val completion = response.body()
                    if (completion != null) {
                        markLessonCompletedLocally(lessonId)
                        val normalizedProgress = if (completion.courseProgressPercent > 1f) {
                            completion.courseProgressPercent / 100f
                        } else {
                            completion.courseProgressPercent
                        }
                        val existingCourse = courseDao.getAllCoursesList().find { it.id == courseId }
                        val finalProgress = maxOf(existingCourse?.progressPercent ?: 0f, normalizedProgress)
                        courseDao.updateCourseProgress(courseId, finalProgress)

                        // Trigger background refresh to sync PostgreSQL state across caches
                        refreshRemoteCourses()
                        refreshRemoteLessons(courseId)
                    }
                    return RtiqaResult.Success(Unit)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    // Offline fallback: save completion locally and enqueue for server sync
                    markLessonCompletedLocally(lessonId)
                    val lessons = lessonDao.getLessonsForCourseList(courseId)
                    val completedCount = lessons.count { it.isCompleted }
                    val totalCount = lessons.size.coerceAtLeast(1)
                    val progressPercent = completedCount.toFloat() / totalCount.toFloat()
                    val existingCourse = courseDao.getAllCoursesList().find { it.id == courseId }
                    val finalProgress = maxOf(existingCourse?.progressPercent ?: 0f, progressPercent)
                    courseDao.updateCourseProgress(courseId, finalProgress)

                    val queued = offlineSyncManager?.enqueueOfflineAction(
                        actionType = "LESSON_PROGRESS_UPDATE",
                        payloadJson = QueuedLesson.adapter.toJson(QueuedLesson(lessonId, courseId, 1.0))
                    )
                    if (queued is RtiqaResult.Error) return queued
                    return RtiqaResult.Success(Unit)
                }
            } else {
                markLessonCompletedLocally(lessonId)

                val lessons = lessonDao.getLessonsForCourseList(courseId)
                val completedCount = lessons.count { it.isCompleted }
                val totalCount = lessons.size.coerceAtLeast(1)
                val progressPercent = completedCount.toFloat() / totalCount.toFloat()

                val existingCourse = courseDao.getAllCoursesList().find { it.id == courseId }
                val finalProgress = maxOf(existingCourse?.progressPercent ?: 0f, progressPercent)
                courseDao.updateCourseProgress(courseId, finalProgress)

                val userId = currentUserIdProvider?.invoke()
                if (userId != null) {
                    remoteSyncDataSource?.syncCourseProgressToCloud(
                        userId = userId,
                        courseId = courseId,
                        progressPercent = finalProgress,
                        completedLessonsCount = completedCount
                    )
                }

                RtiqaResult.Success(Unit)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Failed to mark lesson complete: ${e.message}", cause = e))
        }
    }

    override suspend fun updateLessonProgress(
        lessonId: String,
        courseId: String,
        progressPercent: Float
    ): RtiqaResult<Unit> {
        return try {
            if (progressPercent !in 0f..100f) return RtiqaResult.Error(
                com.rtiqa.core.domain.error.RtiqaError.ValidationError(listOf("Invalid lesson progress"))
            )
            val normalizedProgress = if (progressPercent > 1f) {
                (progressPercent / 100f).coerceIn(0f, 1f)
            } else {
                progressPercent.coerceIn(0f, 1f)
            }
            val score = (normalizedProgress * 100).toInt().coerceIn(0, 100)
            val existingLesson = lessonDao.getLessonById(lessonId)
            val shouldBeCompleted = normalizedProgress >= 1.0f || (existingLesson?.isCompleted == true)

            var remoteSuccess = false
            if (apiService != null) {
                try {
                    val requestDto = LessonProgressRequestDto(
                        completed = shouldBeCompleted,
                        score = score,
                        fraction = if (shouldBeCompleted) 1.0 else normalizedProgress.toDouble()
                    )
                    val response = apiService.updateLessonProgress(
                        courseId = courseId,
                        lessonId = lessonId,
                        request = requestDto
                    )
                    if (response.code() in 400..499 && response.code() !in listOf(408,429)) {
                        return RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError(
                            "Progress rejected", statusCode = response.code()
                        ))
                    }
                    if (response.isSuccessful) {
                        val completion = response.body()
                        if (completion != null) {
                            if (existingLesson != null) {
                                val finalCompleted = existingLesson.isCompleted || shouldBeCompleted
                                lessonDao.updateLessonCompletion(lessonId, finalCompleted)
                            } else {
                                lessonDao.insertLesson(
                                    LessonEntity(
                                        id = lessonId,
                                        courseId = courseId,
                                        title = "الدرس $lessonId",
                                        content = "",
                                        order = 1,
                                        isCompleted = shouldBeCompleted,
                                        audioUrl = null
                                    )
                                )
                            }
                            val serverProgress = if (completion.courseProgressPercent > 1f) {
                                completion.courseProgressPercent / 100f
                            } else {
                                completion.courseProgressPercent
                            }
                            val existingCourse = courseDao.getAllCoursesList().find { it.id == courseId }
                            val finalProgress = maxOf(existingCourse?.progressPercent ?: 0f, serverProgress)
                            courseDao.updateCourseProgress(courseId, finalProgress)

                            refreshRemoteCourses()
                            refreshRemoteLessons(courseId)
                            remoteSuccess = true
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    // Network failure: fallback to local Room update and offline action queue
                }
            }

            if (!remoteSuccess) {
                // Local-first fallback when offline or when network call fails
                if (existingLesson != null) {
                    val finalCompleted = existingLesson.isCompleted || shouldBeCompleted
                    lessonDao.updateLessonCompletion(lessonId, finalCompleted)
                } else {
                    lessonDao.insertLesson(
                        LessonEntity(
                            id = lessonId,
                            courseId = courseId,
                            title = "الدرس $lessonId",
                            content = "",
                            order = 1,
                            isCompleted = shouldBeCompleted,
                            audioUrl = null
                        )
                    )
                }

                // Recalculate course progress from completed lessons without overwriting with individual lesson progress
                val lessons = lessonDao.getLessonsForCourseList(courseId)
                val completedCount = lessons.count { it.isCompleted }
                val totalCount = lessons.size.coerceAtLeast(1)
                val calculatedProgress = completedCount.toFloat() / totalCount.toFloat()
                val existingCourse = courseDao.getAllCoursesList().find { it.id == courseId }
                val finalProgress = maxOf(existingCourse?.progressPercent ?: 0f, calculatedProgress)
                courseDao.updateCourseProgress(courseId, finalProgress)

                val queued = offlineSyncManager?.enqueueOfflineAction(
                    actionType = "LESSON_PROGRESS_UPDATE",
                    payloadJson = QueuedLesson.adapter.toJson(
                        QueuedLesson(lessonId, courseId, if (shouldBeCompleted) 1.0 else normalizedProgress.toDouble())
                    )
                )
                if (queued is RtiqaResult.Error) return queued
            }

            RtiqaResult.Success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to update lesson progress", e))
        }
    }

    override suspend fun saveCourse(course: Course): RtiqaResult<Unit> {
        return try {
            courseDao.insertCourse(course.toEntity())
            RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to save course", e))
        }
    }

    override suspend fun deleteCourse(courseId: String): RtiqaResult<Unit> {
        return try {
            courseDao.deleteCourseById(courseId)
            lessonDao.deleteLessonsForCourse(courseId)
            RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to delete course", e))
        }
    }

    override suspend fun saveLesson(lesson: Lesson): RtiqaResult<Unit> {
        return try {
            lessonDao.insertLesson(lesson.toEntity())
            RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to save lesson", e))
        }
    }

    override suspend fun enrollInCourse(courseId: String): RtiqaResult<Unit> {
        return try {
            val service = apiService
            if (service != null) {
                try {
                    val response = service.enrollInCourse(courseId)
                    if (response.isSuccessful) {
                        courseDao.updateEnrollmentStatus(courseId, true)
                        refreshRemoteCourse(courseId)
                        return RtiqaResult.Success(Unit)
                    } else if (response.code() in 400..499 && response.code() !in listOf(408, 429)) {
                        return RtiqaResult.Error(
                            com.rtiqa.core.domain.error.RtiqaError.NetworkError(
                                "Enrollment rejected (HTTP ${response.code()})",
                                statusCode = response.code()
                            )
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    // Offline fallback updates local Room state
                }
            }
            courseDao.updateEnrollmentStatus(courseId, true)
            val userId = currentUserIdProvider?.invoke()
            if (userId != null) {
                remoteSyncDataSource?.syncCourseProgressToCloud(
                    userId = userId,
                    courseId = courseId,
                    progressPercent = 0f,
                    completedLessonsCount = 0
                )
            }
            RtiqaResult.Success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to enroll in course", e))
        }
    }

    override suspend fun toggleBookmark(courseId: String, isBookmarked: Boolean): RtiqaResult<Unit> {
        return try {
            val previousBookmarked = courseDao.getAllCoursesList().find { it.id == courseId }?.isBookmarked ?: !isBookmarked
            courseDao.updateBookmarkStatus(courseId, isBookmarked)
            val service = apiService
            if (service != null) {
                try {
                    val response = service.toggleCourseBookmark(courseId)
                    if (response.isSuccessful) {
                        val serverBookmarked = response.body()?.isBookmarked ?: isBookmarked
                        courseDao.updateBookmarkStatus(courseId, serverBookmarked)
                    } else if (response.code() in 400..499 && response.code() !in listOf(408, 429)) {
                        courseDao.updateBookmarkStatus(courseId, previousBookmarked)
                        return RtiqaResult.Error(
                            com.rtiqa.core.domain.error.RtiqaError.NetworkError(
                                "Bookmark rejected (HTTP ${response.code()})",
                                statusCode = response.code()
                            )
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    // Offline fallback preserves local Room bookmark toggle
                }
            }
            RtiqaResult.Success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to update bookmark", e))
        }
    }

    override suspend fun toggleCourseDownload(courseId: String, isDownloaded: Boolean): RtiqaResult<Unit> {
        return try {
            courseDao.updateDownloadStatus(courseId, isDownloaded)
            RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.DatabaseError("Failed to update download status", e))
        }
    }

    override suspend fun syncCourses(): RtiqaResult<Unit> {
        return try {
            val userId = currentUserIdProvider?.invoke()
            if (userId != null) {
                remoteSyncDataSource?.fetchUserProfileFromCloud(userId)
            }
            if (apiService != null) {
                val response = apiService.getCourses()
                if (response.isSuccessful) {
                    saveNetworkCoursesToDatabase(response.body().orEmpty())
                    return RtiqaResult.Success(Unit)
                } else {
                    return RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("HTTP ${response.code()}: ${response.message()}", statusCode = response.code()))
                }
            }
            offlineSyncManager?.syncRemoteCourses() ?: RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.SyncError("Failed to sync courses with cloud", e))
        }
    }

    override fun getLearningPaths(discipline: String?): Flow<List<com.rtiqa.core.domain.model.LearningPath>> = kotlinx.coroutines.flow.flow {
        val service = apiService
        if (service != null) {
            try {
                val res = service.getLearningPaths(discipline)
                if (res.isSuccessful) {
                    val dtos = res.body().orEmpty()
                    val paths = dtos.map { dto ->
                        com.rtiqa.core.domain.model.LearningPath(
                            id = dto.id,
                            orgId = dto.organizationId,
                            title = dto.titleAr,
                            description = dto.descriptionAr,
                            category = dto.targetDiscipline,
                            courseIds = dto.courses.map { it.id },
                            titleEn = dto.titleEn,
                            descriptionEn = dto.descriptionEn,
                            targetDiscipline = dto.targetDiscipline,
                            targetLevel = dto.targetLevel,
                            targetAgeGroup = dto.targetAgeGroup,
                            totalCourses = dto.totalCourses,
                            estimatedTotalHours = dto.estimatedTotalHours,
                            iconName = dto.iconName,
                            status = dto.status
                        )
                    }
                    emit(paths)
                    return@flow
                }
            } catch (e: Exception) {
                // Fall through to fallback
            }
        }
        emit(emptyList())
    }

    override suspend fun getSmartRecommendations(): List<com.rtiqa.core.domain.model.SmartRecommendation> {
        val service = apiService
        if (service != null) {
            try {
                val res = service.getSmartRecommendations()
                if (res.isSuccessful) {
                    return res.body().orEmpty().map {
                        com.rtiqa.core.domain.model.SmartRecommendation(
                            id = "rec_${it.courseId}",
                            studentId = "current_student",
                            courseId = it.courseId,
                            courseTitle = it.titleAr,
                            reasonText = it.reasonAr,
                            confidenceScore = it.matchScore / 100f,
                            titleAr = it.titleAr,
                            titleEn = it.titleEn,
                            reasonAr = it.reasonAr,
                            reasonEn = it.reasonEn,
                            level = it.level
                        )
                    }
                }
            } catch (e: Exception) {
                // Fallback
            }
        }
        return emptyList()
    }

    override suspend fun getUserSkillsMastery(): List<com.rtiqa.core.domain.model.SkillMastery> {
        val service = apiService
        if (service != null) {
            try {
                val res = service.getUserSkillsMastery()
                if (res.isSuccessful) {
                    return res.body().orEmpty().map {
                        com.rtiqa.core.domain.model.SkillMastery(
                            skillCode = it.skillCode,
                            skillNameAr = it.skillNameAr,
                            skillNameEn = it.skillNameEn,
                            discipline = it.discipline,
                            masteryScore = it.masteryScore
                        )
                    }
                }
            } catch (e: Exception) {
                // Fallback
            }
        }
        return emptyList()
    }

    override suspend fun saveLearningResume(courseId: String, lessonId: String, positionSeconds: Int): RtiqaResult<Unit> {
        val safePosition = positionSeconds.coerceAtLeast(0)
        val localCourse = courseDao.getAllCoursesList().find { it.id == courseId }
        val localLesson = lessonDao.getLessonById(lessonId)
        val localResume = com.rtiqa.core.domain.model.LearningResume(
            courseId = courseId,
            courseTitle = localCourse?.title ?: "",
            lastLessonId = lessonId,
            lastLessonTitle = localLesson?.title ?: "",
            lastPositionSeconds = safePosition,
            progressPercent = localCourse?.progressPercent ?: 0f,
            updatedAt = System.currentTimeMillis()
        )
        resumeCache[courseId] = localResume

        val service = apiService ?: return RtiqaResult.Success(Unit)
        return try {
            val response = service.saveLearningResume(
                courseId,
                com.rtiqa.core.network.api.NetworkSaveResumeRequestDto(lessonId, safePosition)
            )
            if (response.isSuccessful && response.body()?.get("success") == true) {
                RtiqaResult.Success(Unit)
            } else if (response.code() in 400..499 && response.code() !in listOf(408, 429)) {
                RtiqaResult.Error(
                    com.rtiqa.core.domain.error.RtiqaError.NetworkError(
                        "Resume rejected (HTTP ${response.code()})",
                        statusCode = response.code()
                    )
                )
            } else {
                RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.SyncError("Resume not saved"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: java.io.IOException) {
            // Keep cached locally so learner can resume even while offline
            RtiqaResult.Success(Unit)
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.SyncError("Resume not saved", e))
        }
    }

    override suspend fun getLearningResume(courseId: String): com.rtiqa.core.domain.model.LearningResume? {
        val service = apiService
        if (service != null) {
            try {
                val res = service.getLearningResume(courseId)
                if (res.isSuccessful) {
                    val dto = res.body()
                    if (dto != null) {
                        val resume = com.rtiqa.core.domain.model.LearningResume(
                            courseId = dto.courseId,
                            courseTitle = dto.courseTitle,
                            lastLessonId = dto.lastLessonId,
                            lastLessonTitle = dto.lastLessonTitle,
                            lastPositionSeconds = dto.lastPositionSeconds,
                            progressPercent = dto.progressPercent,
                            updatedAt = dto.updatedAt
                        )
                        resumeCache[courseId] = resume
                        return resume
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline fallback returns locally cached resume position
            }
        }
        return resumeCache[courseId]
    }

    override suspend fun getCurriculumFrameworks(
        programType: String?,
        countryCode: String?
    ): List<com.rtiqa.core.domain.model.CurriculumFramework> {
        val service = apiService ?: return emptyList()
        return try {
            val res = service.getCurriculumFrameworks(programType, countryCode)
            if (res.isSuccessful) res.body().orEmpty().map { it.toDomain() } else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun getCourseUnits(courseId: String): List<com.rtiqa.core.domain.model.CourseUnit> {
        val service = apiService ?: return emptyList()
        return try {
            val res = service.getCourseUnits(courseId)
            if (res.isSuccessful) res.body().orEmpty().map { it.toDomain() } else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun fetchFilteredCourses(
        filters: com.rtiqa.core.domain.model.CourseFilters
    ): RtiqaResult<List<Course>> {
        val service = apiService
        if (service != null) {
            try {
                val res = service.getCourses(
                    category = filters.category?.takeIf { it.isNotBlank() && it != "الكل" && !it.equals("ALL", true) },
                    programType = filters.programType?.takeIf { it.isNotBlank() && !it.equals("ALL", true) },
                    countryCode = filters.countryCode?.takeIf { it.isNotBlank() },
                    educationSystem = filters.educationSystem?.takeIf { it.isNotBlank() },
                    stage = filters.stage?.takeIf { it.isNotBlank() },
                    gradeLevel = filters.gradeLevel?.takeIf { it.isNotBlank() },
                    semester = filters.semester?.takeIf { it.isNotBlank() },
                    ageGroup = filters.ageGroup?.takeIf { it.isNotBlank() && !it.equals("ALL", true) },
                    discipline = filters.discipline?.takeIf { it.isNotBlank() && !it.equals("ALL", true) },
                    language = filters.language?.takeIf { it.isNotBlank() },
                    bookmarkedOnly = if (filters.bookmarkedOnly) true else null,
                    search = filters.search?.takeIf { it.isNotBlank() }
                )
                if (res.isSuccessful) {
                    val dtos = res.body().orEmpty()
                    saveNetworkCoursesToDatabase(dtos)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline fallback reads local Room cache
            }
        }
        val filtered = courseDao.getAllCoursesList().map { it.toDomain() }.filter { course ->
            (filters.category.isNullOrBlank() || filters.category == "الكل" || filters.category.equals("ALL", true) || course.category.equals(filters.category, true)) &&
                (filters.programType.isNullOrBlank() || filters.programType.equals("ALL", true) || course.programType.equals(filters.programType, true)) &&
                (filters.countryCode.isNullOrBlank() || course.countryCode.equals(filters.countryCode, true)) &&
                (filters.educationSystem.isNullOrBlank() || course.educationSystem.equals(filters.educationSystem, true)) &&
                (filters.stage.isNullOrBlank() || course.stage.equals(filters.stage, true)) &&
                (filters.gradeLevel.isNullOrBlank() || course.gradeLevel.equals(filters.gradeLevel, true)) &&
                (filters.semester.isNullOrBlank() || course.semester.equals(filters.semester, true)) &&
                (filters.language.isNullOrBlank() || course.languageCode.equals(filters.language, true)) &&
                (filters.discipline.isNullOrBlank() || filters.discipline.equals("ALL", true) || course.discipline.equals(filters.discipline, true)) &&
                (filters.ageGroup.isNullOrBlank() || filters.ageGroup.equals("ALL", true) || course.targetAgeGroup.equals("ALL", true) || course.targetAgeGroup.equals(filters.ageGroup, true)) &&
                (!filters.bookmarkedOnly || course.isBookmarked) &&
                (!filters.downloadedOnly || course.isDownloaded) &&
                (filters.search.isNullOrBlank() ||
                    course.title.contains(filters.search!!, true) ||
                    (course.titleEn?.contains(filters.search!!, true) == true) ||
                    course.description.contains(filters.search!!, true))
        }
        return RtiqaResult.Success(filtered)
    }

    override suspend fun createCourseAuthoring(course: Course): RtiqaResult<Course> {
        val service = apiService ?: return RtiqaResult.Error(
            com.rtiqa.core.domain.error.RtiqaError.NetworkError("Server connection required to publish courses")
        )
        return try {
            val res = service.createCourse(
                com.rtiqa.core.network.api.NetworkCreateCourseRequestDto(
                    title = course.title,
                    description = course.description,
                    category = course.category,
                    difficulty = course.level,
                    durationMinutes = course.durationMinutes,
                    titleEn = course.titleEn,
                    descriptionEn = course.descriptionEn,
                    targetAgeGroup = course.targetAgeGroup,
                    discipline = course.discipline,
                    contentStatus = course.contentStatus,
                    isOfflineDownloadable = course.isOfflineDownloadable,
                    programType = course.programType,
                    countryCode = course.countryCode,
                    educationSystem = course.educationSystem,
                    stage = course.stage,
                    gradeLevel = course.gradeLevel,
                    semester = course.semester,
                    languageCode = course.languageCode,
                    licenseType = course.licenseType,
                    sourceAttribution = course.sourceAttribution,
                    sourceUrl = course.sourceUrl,
                    verificationStatus = course.verificationStatus,
                    curriculumFrameworkId = course.curriculumFrameworkId
                )
            )
            if (res.isSuccessful) {
                val created = res.body() ?: return RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Empty create course response"))
                val entity = created.toEntity(existingSchoolId = course.schoolId)
                courseDao.insertCourse(entity)
                RtiqaResult.Success(entity.toDomain())
            } else {
                RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("HTTP ${res.code()}: ${res.message()}", statusCode = res.code()))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Failed to create course: ${e.message}", cause = e))
        }
    }

    override suspend fun createCourseUnit(
        courseId: String,
        titleAr: String,
        titleEn: String?,
        descriptionAr: String
    ): RtiqaResult<com.rtiqa.core.domain.model.CourseUnit> {
        val service = apiService ?: return RtiqaResult.Error(
            com.rtiqa.core.domain.error.RtiqaError.NetworkError("Server connection required to create units")
        )
        return try {
            val res = service.createCourseUnit(
                courseId,
                com.rtiqa.core.network.api.NetworkCreateUnitRequestDto(
                    titleAr = titleAr,
                    titleEn = titleEn,
                    descriptionAr = descriptionAr
                )
            )
            if (res.isSuccessful) {
                val dto = res.body() ?: return RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Empty unit response"))
                RtiqaResult.Success(dto.toDomain())
            } else {
                RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("HTTP ${res.code()}: ${res.message()}", statusCode = res.code()))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Failed to create unit: ${e.message}", cause = e))
        }
    }

    override suspend fun createLessonAuthoring(lesson: Lesson): RtiqaResult<Lesson> {
        val service = apiService ?: return RtiqaResult.Error(
            com.rtiqa.core.domain.error.RtiqaError.NetworkError("Server connection required to publish lessons")
        )
        return try {
            val res = service.createLesson(
                lesson.courseId,
                com.rtiqa.core.network.api.NetworkCreateLessonRequestDto(
                    title = lesson.title,
                    content = lesson.content,
                    moduleOrder = lesson.order.takeIf { it > 0 },
                    estimatedMinutes = lesson.estimatedMinutes.takeIf { it > 0 },
                    audioUrl = lesson.audioUrl,
                    titleEn = lesson.titleEn,
                    contentEn = lesson.contentEn,
                    lessonType = lesson.lessonType,
                    videoUrl = lesson.videoUrl,
                    interactivePayloadJson = lesson.interactivePayloadJson,
                    skillsGained = lesson.skillsGained,
                    unitId = lesson.unitId,
                    topicTag = lesson.topicTag,
                    licenseType = lesson.licenseType,
                    sourceAttribution = lesson.sourceAttribution,
                    sourceUrl = lesson.sourceUrl
                )
            )
            if (res.isSuccessful) {
                val dto = res.body() ?: return RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Empty lesson response"))
                val entity = dto.toEntity(existingSchoolId = lesson.schoolId)
                lessonDao.insertLesson(entity)
                RtiqaResult.Success(entity.toDomain())
            } else {
                RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("HTTP ${res.code()}: ${res.message()}", statusCode = res.code()))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(com.rtiqa.core.domain.error.RtiqaError.NetworkError("Failed to create lesson: ${e.message}", cause = e))
        }
    }
}
