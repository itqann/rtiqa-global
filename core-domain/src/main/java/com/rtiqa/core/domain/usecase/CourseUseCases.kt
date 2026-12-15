package com.rtiqa.core.domain.usecase

import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.model.Course
import com.rtiqa.core.domain.model.Lesson
import com.rtiqa.core.domain.model.PageRequest
import com.rtiqa.core.domain.model.PagedData
import com.rtiqa.core.domain.repository.CourseRepositoryContract
import com.rtiqa.core.domain.repository.DownloadManagerContract
import com.rtiqa.core.domain.repository.UserRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull

/**
 * Use case to retrieve all available courses.
 */
class GetCoursesUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(): Flow<List<Course>> = courseRepository.getCourses()
}

class GetCoursesForSchoolUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(schoolId: String): Flow<List<Course>> = courseRepository.getCoursesForSchool(schoolId)
}

/**
 * Use case to retrieve paged courses with optional filter.
 */
class GetPagedCoursesUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(request: PageRequest): Flow<PagedData<Course>> {
        return courseRepository.getPagedCourses(request)
    }
}

/**
 * Use case to retrieve course detail by ID.
 */
class GetCourseDetailUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(courseId: String): Flow<Course?> = courseRepository.getCourseById(courseId)
}

/**
 * Use case to retrieve lessons associated with a course.
 */
class GetLessonsForCourseUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(courseId: String): Flow<List<Lesson>> = courseRepository.getLessonsForCourse(courseId)
}

/**
 * Use case to mark a lesson as completed, triggering XP rewards for the user.
 */
class CompleteLessonUseCase(
    private val courseRepository: CourseRepositoryContract,
    private val userRepository: UserRepositoryContract
) {
    private val completedLessonIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend operator fun invoke(lessonId: String, courseId: String): RtiqaResult<Unit> {
        if (lessonId.isBlank() || courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Invalid lesson or course identifier.")))
        }
        val wasAlreadyCompleted = completedLessonIds.contains(lessonId)
        val completeResult = courseRepository.markLessonCompleted(lessonId, courseId)
        if (completeResult is RtiqaResult.Success && !wasAlreadyCompleted) {
            completedLessonIds.add(lessonId)
            // Reward 25 XP only once for newly completed lesson
            userRepository.addXp(25)
        }
        return completeResult
    }
}

/**
 * Use case to search courses by query keyword.
 */
class SearchCoursesUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(query: String): List<Course> {
        if (query.trim().isEmpty()) return emptyList()
        return courseRepository.searchCourses(query.trim())
    }
}

/**
 * Use case to trigger course content download for offline availability.
 */
class DownloadCourseUseCase(
    private val downloadManager: DownloadManagerContract
) {
    suspend operator fun invoke(courseId: String): RtiqaResult<Unit> {
        if (courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Course ID cannot be blank.")))
        }
        return downloadManager.downloadCourse(courseId)
    }
}

/**
 * Use case to save/create a course in the platform.
 */
class SaveCourseUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(course: Course): RtiqaResult<Unit> {
        if (course.title.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Course title cannot be blank.")))
        }
        return courseRepository.saveCourse(course)
    }
}

/**
 * Use case to delete a course from the platform.
 */
class DeleteCourseUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(courseId: String): RtiqaResult<Unit> {
        if (courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Course ID cannot be blank.")))
        }
        return courseRepository.deleteCourse(courseId)
    }
}

/**
 * Use case to enroll in a course.
 */
class EnrollCourseUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(courseId: String): RtiqaResult<Unit> {
        if (courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Course ID cannot be blank.")))
        }
        return courseRepository.enrollInCourse(courseId)
    }
}

/**
 * Use case to toggle bookmark state for a course.
 */
class ToggleBookmarkUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(courseId: String, isBookmarked: Boolean): RtiqaResult<Unit> {
        if (courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Course ID cannot be blank.")))
        }
        return courseRepository.toggleBookmark(courseId, isBookmarked)
    }
}

/**
 * Use case to sync courses with cloud server.
 */
class SyncCoursesUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(): RtiqaResult<Unit> {
        return courseRepository.syncCourses()
    }
}

/**
 * Use case to retrieve lesson detail by ID.
 */
class GetLessonDetailUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(lessonId: String): Flow<Lesson?> = courseRepository.getLessonById(lessonId)
}

/**
 * Use case to retrieve the next lesson in sequence for a course.
 */
class GetNextLessonUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    operator fun invoke(courseId: String, currentLessonId: String): Flow<Lesson?> =
        courseRepository.getNextLesson(courseId, currentLessonId)
}

/**
 * Use case to automatically save student playback or reading progress for a lesson.
 */
class SaveLessonProgressUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(lessonId: String, courseId: String, progressPercent: Float): RtiqaResult<Unit> {
        if (lessonId.isBlank() || courseId.isBlank()) {
            return RtiqaResult.Error(RtiqaError.ValidationError(listOf("Invalid lesson or course ID")))
        }
        val clampedProgress = progressPercent.coerceIn(0f, 1f)
        return courseRepository.updateLessonProgress(lessonId, courseId, clampedProgress)
    }
}

class GetUserSkillsMasteryUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(): List<com.rtiqa.core.domain.model.SkillMastery> =
        courseRepository.getUserSkillsMastery()
}

class SaveLearningResumeUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(courseId: String, lessonId: String, positionSeconds: Int): RtiqaResult<Unit> =
        courseRepository.saveLearningResume(courseId, lessonId, positionSeconds)
}

class GetLearningResumeUseCase(
    private val courseRepository: CourseRepositoryContract
) {
    suspend operator fun invoke(courseId: String): com.rtiqa.core.domain.model.LearningResume? =
        courseRepository.getLearningResume(courseId)
}

