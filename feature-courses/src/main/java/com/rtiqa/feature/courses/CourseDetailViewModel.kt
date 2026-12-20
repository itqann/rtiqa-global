package com.rtiqa.feature.courses

import androidx.lifecycle.viewModelScope
import com.rtiqa.core.domain.model.Course
import com.rtiqa.core.domain.model.CourseUnit
import com.rtiqa.core.domain.model.LearningResume
import com.rtiqa.core.domain.model.Lesson
import com.rtiqa.core.domain.repository.CourseRepositoryContract
import com.rtiqa.core.domain.repository.DownloadManagerContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.domain.usecase.CompleteLessonUseCase
import com.rtiqa.core.domain.usecase.DownloadCourseUseCase
import com.rtiqa.core.domain.usecase.EnrollCourseUseCase
import com.rtiqa.core.domain.usecase.GetCourseDetailUseCase
import com.rtiqa.core.domain.usecase.GetLessonsForCourseUseCase
import com.rtiqa.core.domain.usecase.ToggleBookmarkUseCase
import com.rtiqa.core.ui.base.BaseViewModel
import com.rtiqa.core.ui.base.ViewUiAction
import com.rtiqa.core.ui.base.ViewUiEvent
import com.rtiqa.core.ui.base.ViewUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

data class CourseDetailUiState(
    val courseId: String = "",
    val course: Course? = null,
    val units: List<CourseUnit> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val resume: LearningResume? = null,
    val downloadProgress: Float = 0f,
    val isDownloading: Boolean = false,
    val isLoading: Boolean = true,
    val errorMessage: String? = null
) : ViewUiState

sealed interface CourseDetailUiAction : ViewUiAction {
    data class LoadCourseDetail(val id: String) : CourseDetailUiAction
    data class LessonClicked(val lessonId: String) : CourseDetailUiAction
    data class MarkLessonCompleted(val lessonId: String) : CourseDetailUiAction
    data class CreateUnitRequested(val titleAr: String, val titleEn: String?) : CourseDetailUiAction
    data class CreateLessonRequested(
        val title: String,
        val titleEn: String?,
        val content: String,
        val lessonType: String,
        val unitId: String?,
        val estimatedMinutes: Int
    ) : CourseDetailUiAction
    object EnrollClicked : CourseDetailUiAction
    object BookmarkToggled : CourseDetailUiAction
    object StartQuizClicked : CourseDetailUiAction
    object DownloadCourseClicked : CourseDetailUiAction
    object DeleteDownloadClicked : CourseDetailUiAction
}

sealed interface CourseDetailUiEvent : ViewUiEvent {
    data class NavigateToLessonViewer(val lessonId: String) : CourseDetailUiEvent
    data class NavigateToQuiz(val courseId: String) : CourseDetailUiEvent
    data class ShowToast(val message: String) : CourseDetailUiEvent
}

class CourseDetailViewModel(
    private val getCourseDetailUseCase: GetCourseDetailUseCase,
    private val getLessonsForCourseUseCase: GetLessonsForCourseUseCase,
    private val downloadCourseUseCase: DownloadCourseUseCase,
    private val enrollCourseUseCase: EnrollCourseUseCase? = null,
    private val toggleBookmarkUseCase: ToggleBookmarkUseCase? = null,
    private val completeLessonUseCase: CompleteLessonUseCase? = null,
    private val courseRepository: CourseRepositoryContract? = null,
    private val downloadManager: DownloadManagerContract? = null
) : BaseViewModel<CourseDetailUiState, CourseDetailUiAction, CourseDetailUiEvent>(CourseDetailUiState()) {

    private var detailJob: Job? = null
    private var downloadObserveJob: Job? = null

    override fun onAction(action: CourseDetailUiAction) {
        when (action) {
            is CourseDetailUiAction.LoadCourseDetail -> observeCourse(action.id)
            is CourseDetailUiAction.LessonClicked -> sendEvent(CourseDetailUiEvent.NavigateToLessonViewer(action.lessonId))
            is CourseDetailUiAction.MarkLessonCompleted -> markLessonCompleted(action.lessonId)
            is CourseDetailUiAction.CreateUnitRequested -> createUnit(action)
            is CourseDetailUiAction.CreateLessonRequested -> createLesson(action)
            is CourseDetailUiAction.EnrollClicked -> enrollCourse()
            is CourseDetailUiAction.BookmarkToggled -> toggleBookmark()
            is CourseDetailUiAction.StartQuizClicked -> {
                if (currentState.courseId.isNotBlank()) {
                    sendEvent(CourseDetailUiEvent.NavigateToQuiz(currentState.courseId))
                }
            }
            is CourseDetailUiAction.DownloadCourseClicked -> downloadCourse()
            is CourseDetailUiAction.DeleteDownloadClicked -> deleteDownload()
        }
    }

    private fun observeCourse(id: String) {
        detailJob?.cancel()
        downloadObserveJob?.cancel()
        setState { copy(courseId = id, isLoading = true) }

        detailJob = combine(
            getCourseDetailUseCase(id),
            getLessonsForCourseUseCase(id)
        ) { course, lessons ->
            val computedProgress = if (course != null && lessons.isNotEmpty()) {
                val completedCount = lessons.count { it.isCompleted }
                val calculated = completedCount.toFloat() / lessons.size.toFloat()
                maxOf(course.normalizedProgress(), calculated)
            } else {
                course?.normalizedProgress() ?: 0f
            }
            val effectiveCourse = course?.copy(progressPercent = computedProgress)
            setState {
                copy(
                    course = effectiveCourse,
                    lessons = lessons,
                    isLoading = false,
                    errorMessage = if (course == null) "لم يتم العثور على المقرر" else null
                )
            }
        }.launchIn(viewModelScope)

        courseRepository?.let { repo ->
            viewModelScope.launch {
                val units = repo.getCourseUnits(id)
                setState { copy(units = units) }
            }
            viewModelScope.launch {
                val resume = repo.getLearningResume(id)
                setState { copy(resume = resume) }
            }
        }

        downloadManager?.let { dm ->
            downloadObserveJob = dm.observeCourseDownloadProgress(id)
                .onEach { p ->
                    setState { copy(downloadProgress = p, isDownloading = p > 0f && p < 1f) }
                }
                .launchIn(viewModelScope)
        }
    }

    private fun enrollCourse() {
        val id = currentState.courseId
        if (id.isBlank()) return
        viewModelScope.launch {
            when (val result = enrollCourseUseCase?.invoke(id)) {
                is RtiqaResult.Success -> sendEvent(CourseDetailUiEvent.ShowToast("تم التسجيل في المقرر بنجاح"))
                is RtiqaResult.Error -> sendEvent(CourseDetailUiEvent.ShowToast(result.error.message))
                else -> Unit
            }
        }
    }

    private fun toggleBookmark() {
        val course = currentState.course ?: return
        viewModelScope.launch {
            toggleBookmarkUseCase?.invoke(course.id, !course.isBookmarked)
        }
    }

    private fun markLessonCompleted(lessonId: String) {
        val courseId = currentState.courseId
        if (courseId.isBlank() || lessonId.isBlank()) return
        if (currentState.lessons.find { it.id == lessonId }?.isCompleted == true) return

        viewModelScope.launch {
            when (val result = completeLessonUseCase?.invoke(lessonId, courseId)) {
                is RtiqaResult.Success -> sendEvent(CourseDetailUiEvent.ShowToast("تم إكمال الدرس وحفظ تقدمك"))
                is RtiqaResult.Error -> sendEvent(CourseDetailUiEvent.ShowToast(result.error.message))
                else -> Unit
            }
        }
    }

    private fun downloadCourse() {
        val id = currentState.courseId
        if (id.isBlank()) return
        viewModelScope.launch {
            setState { copy(isDownloading = true) }
            when (val result = downloadCourseUseCase(id)) {
                is RtiqaResult.Success -> {
                    setState { copy(isDownloading = false, downloadProgress = 1f) }
                    sendEvent(CourseDetailUiEvent.ShowToast("تم تحميل جميع دروس المقرر للعمل دون إنترنت"))
                }
                is RtiqaResult.Error -> {
                    setState { copy(isDownloading = false, downloadProgress = 0f) }
                    sendEvent(CourseDetailUiEvent.ShowToast(result.error.message))
                }
                is RtiqaResult.Loading -> Unit
            }
        }
    }

    private fun deleteDownload() {
        val id = currentState.courseId
        val dm = downloadManager ?: return
        viewModelScope.launch {
            when (val result = dm.deleteCourseDownload(id)) {
                is RtiqaResult.Success -> {
                    setState { copy(downloadProgress = 0f, isDownloading = false) }
                    sendEvent(CourseDetailUiEvent.ShowToast("تمت إزالة النسخة المحملة"))
                }
                is RtiqaResult.Error -> sendEvent(CourseDetailUiEvent.ShowToast(result.error.message))
                is RtiqaResult.Loading -> Unit
            }
        }
    }

    private fun createUnit(action: CourseDetailUiAction.CreateUnitRequested) {
        val repo = courseRepository ?: return
        val courseId = currentState.courseId
        if (courseId.isBlank() || action.titleAr.isBlank()) return
        viewModelScope.launch {
            when (val res = repo.createCourseUnit(courseId, action.titleAr, action.titleEn)) {
                is RtiqaResult.Success -> {
                    val units = repo.getCourseUnits(courseId)
                    setState { copy(units = units) }
                    sendEvent(CourseDetailUiEvent.ShowToast("تمت إضافة الوحدة الدراسية"))
                }
                is RtiqaResult.Error -> sendEvent(CourseDetailUiEvent.ShowToast(res.error.message))
                is RtiqaResult.Loading -> Unit
            }
        }
    }

    private fun createLesson(action: CourseDetailUiAction.CreateLessonRequested) {
        val repo = courseRepository ?: return
        val courseId = currentState.courseId
        if (courseId.isBlank() || action.title.isBlank()) return
        viewModelScope.launch {
            val lesson = Lesson(
                id = "",
                courseId = courseId,
                title = action.title.trim(),
                titleEn = action.titleEn?.trim()?.ifBlank { null },
                content = action.content.trim(),
                order = currentState.lessons.size + 1,
                lessonType = action.lessonType,
                unitId = action.unitId,
                estimatedMinutes = action.estimatedMinutes.coerceAtLeast(1)
            )
            when (val res = repo.createLessonAuthoring(lesson)) {
                is RtiqaResult.Success -> sendEvent(CourseDetailUiEvent.ShowToast("تمت إضافة الدرس بنجاح"))
                is RtiqaResult.Error -> sendEvent(CourseDetailUiEvent.ShowToast(res.error.message))
                is RtiqaResult.Loading -> Unit
            }
        }
    }
}
