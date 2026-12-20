package com.rtiqa.feature.courses

import androidx.lifecycle.viewModelScope
import com.rtiqa.core.domain.model.Course
import com.rtiqa.core.domain.model.CourseFilters
import com.rtiqa.core.domain.model.CurriculumFramework
import com.rtiqa.core.domain.model.LearningPath
import com.rtiqa.core.domain.model.PageRequest
import com.rtiqa.core.domain.model.ProgramType
import com.rtiqa.core.domain.model.SmartRecommendation
import com.rtiqa.core.domain.repository.CourseRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.domain.usecase.DownloadCourseUseCase
import com.rtiqa.core.domain.usecase.GetPagedCoursesUseCase
import com.rtiqa.core.domain.usecase.SearchCoursesUseCase
import com.rtiqa.core.domain.usecase.SyncCoursesUseCase
import com.rtiqa.core.domain.usecase.ToggleBookmarkUseCase
import com.rtiqa.core.ui.base.BaseViewModel
import com.rtiqa.core.ui.base.ViewUiAction
import com.rtiqa.core.ui.base.ViewUiEvent
import com.rtiqa.core.ui.base.ViewUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

data class CoursesListUiState(
    val courses: List<Course> = emptyList(),
    val selectedCategory: String? = null,
    val selectedProgramType: ProgramType = ProgramType.ALL,
    val bookmarkedOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
    val searchQuery: String = "",
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val isCreatingCourse: Boolean = false,
    val totalCount: Int = 0,
    val currentPage: Int = 1,
    val frameworks: List<CurriculumFramework> = emptyList(),
    val learningPaths: List<LearningPath> = emptyList(),
    val recommendations: List<SmartRecommendation> = emptyList(),
    val errorMessage: String? = null
) : ViewUiState

sealed interface CoursesListUiAction : ViewUiAction {
    data class CategoryFilterSelected(val category: String?) : CoursesListUiAction
    data class ProgramTypeSelected(val programType: ProgramType) : CoursesListUiAction
    data class ToggleBookmarkedOnly(val enabled: Boolean) : CoursesListUiAction
    data class ToggleDownloadedOnly(val enabled: Boolean) : CoursesListUiAction
    data class SearchQueryChanged(val query: String) : CoursesListUiAction
    data class DownloadCourseRequested(val courseId: String) : CoursesListUiAction
    data class BookmarkToggled(val courseId: String, val isBookmarked: Boolean) : CoursesListUiAction
    data class CourseClicked(val courseId: String) : CoursesListUiAction
    data class CreateCourseRequested(
        val title: String,
        val titleEn: String?,
        val description: String,
        val category: String,
        val discipline: String,
        val programType: String,
        val level: String,
        val countryCode: String?,
        val stage: String?,
        val gradeLevel: String?,
        val licenseType: String?,
        val sourceAttribution: String?,
        val contentStatus: String = "DRAFT",
        val educationSystem: String? = null,
        val semester: String? = null,
        val languageCode: String = "ar",
        val sourceUrl: String? = null,
        val curriculumFrameworkId: String? = null
    ) : CoursesListUiAction
    object SyncRequested : CoursesListUiAction
    object LoadNextPage : CoursesListUiAction
}

sealed interface CoursesListUiEvent : ViewUiEvent {
    data class NavigateToCourseDetail(val courseId: String) : CoursesListUiEvent
    data class ShowMessage(val message: String) : CoursesListUiEvent
}

class CoursesListViewModel(
    private val getPagedCoursesUseCase: GetPagedCoursesUseCase,
    private val searchCoursesUseCase: SearchCoursesUseCase,
    private val downloadCourseUseCase: DownloadCourseUseCase,
    private val toggleBookmarkUseCase: ToggleBookmarkUseCase? = null,
    private val syncCoursesUseCase: SyncCoursesUseCase? = null,
    private val courseRepository: CourseRepositoryContract? = null
) : BaseViewModel<CoursesListUiState, CoursesListUiAction, CoursesListUiEvent>(CoursesListUiState()) {

    private var coursesJob: Job? = null
    private var searchJob: Job? = null

    init {
        loadCourses()
        loadCatalogExtras()
    }

    private fun loadCatalogExtras() {
        val repo = courseRepository ?: return
        viewModelScope.launch {
            val programParam = currentState.selectedProgramType.code.takeIf { it != "ALL" }
            val frameworks = repo.getCurriculumFrameworks(programType = programParam)
            setState { copy(frameworks = frameworks) }
        }
        viewModelScope.launch {
            val recs = repo.getSmartRecommendations()
            setState { copy(recommendations = recs) }
        }
        repo.getLearningPaths()
            .catch { /* keep empty on offline */ }
            .onEach { paths -> setState { copy(learningPaths = paths) } }
            .launchIn(viewModelScope)
    }

    private fun loadCourses() {
        coursesJob?.cancel()
        setState { copy(isLoading = currentState.courses.isEmpty()) }
        val request = PageRequest(
            page = currentState.currentPage,
            pageSize = 50,
            searchQuery = currentState.searchQuery.ifBlank { null },
            filterCategory = currentState.selectedCategory
        )
        coursesJob = getPagedCoursesUseCase(request)
            .onEach { paged ->
                val filtered = applyClientFilters(paged.items)
                setState {
                    copy(
                        courses = filtered,
                        totalCount = filtered.size,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    private fun applyClientFilters(items: List<Course>): List<Course> {
        val state = currentState
        return items.filter { course ->
            val matchesProgram = state.selectedProgramType == ProgramType.ALL ||
                course.programType.equals(state.selectedProgramType.code, ignoreCase = true)
            val matchesBookmark = !state.bookmarkedOnly || course.isBookmarked
            val matchesDownloaded = !state.downloadedOnly || course.isDownloaded
            val matchesSearch = state.searchQuery.isBlank() ||
                course.title.contains(state.searchQuery, ignoreCase = true) ||
                (course.titleEn?.contains(state.searchQuery, ignoreCase = true) == true) ||
                course.description.contains(state.searchQuery, ignoreCase = true)
            matchesProgram && matchesBookmark && matchesDownloaded && matchesSearch
        }
    }

    private fun triggerRemoteFilterRefresh() {
        val repo = courseRepository ?: return
        viewModelScope.launch {
            val state = currentState
            repo.fetchFilteredCourses(
                CourseFilters(
                    category = state.selectedCategory,
                    programType = state.selectedProgramType.code.takeIf { it != "ALL" },
                    bookmarkedOnly = state.bookmarkedOnly,
                    downloadedOnly = state.downloadedOnly,
                    search = state.searchQuery.ifBlank { null }
                )
            )
        }
    }

    override fun onAction(action: CoursesListUiAction) {
        when (action) {
            is CoursesListUiAction.CategoryFilterSelected -> {
                setState { copy(selectedCategory = action.category, currentPage = 1) }
                loadCourses()
                triggerRemoteFilterRefresh()
            }
            is CoursesListUiAction.ProgramTypeSelected -> {
                setState { copy(selectedProgramType = action.programType, currentPage = 1) }
                loadCourses()
                loadCatalogExtras()
                triggerRemoteFilterRefresh()
            }
            is CoursesListUiAction.ToggleBookmarkedOnly -> {
                setState { copy(bookmarkedOnly = action.enabled, currentPage = 1) }
                loadCourses()
            }
            is CoursesListUiAction.ToggleDownloadedOnly -> {
                setState { copy(downloadedOnly = action.enabled, currentPage = 1) }
                loadCourses()
            }
            is CoursesListUiAction.SearchQueryChanged -> {
                setState { copy(searchQuery = action.query, currentPage = 1) }
                searchJob?.cancel()
                searchJob = viewModelScope.launch {
                    delay(300)
                    loadCourses()
                    triggerRemoteFilterRefresh()
                }
            }
            is CoursesListUiAction.DownloadCourseRequested -> downloadCourse(action.courseId)
            is CoursesListUiAction.BookmarkToggled -> toggleBookmark(action.courseId, action.isBookmarked)
            is CoursesListUiAction.CourseClicked -> sendEvent(CoursesListUiEvent.NavigateToCourseDetail(action.courseId))
            is CoursesListUiAction.CreateCourseRequested -> createCourse(action)
            is CoursesListUiAction.SyncRequested -> syncCourses()
            is CoursesListUiAction.LoadNextPage -> {
                setState { copy(currentPage = currentPage + 1) }
                loadCourses()
            }
        }
    }

    private fun toggleBookmark(courseId: String, isBookmarked: Boolean) {
        viewModelScope.launch {
            toggleBookmarkUseCase?.invoke(courseId, isBookmarked)
        }
    }

    private fun syncCourses() {
        viewModelScope.launch {
            setState { copy(isSyncing = true) }
            val result = syncCoursesUseCase?.invoke()
            loadCatalogExtras()
            setState { copy(isSyncing = false) }
            when (result) {
                is RtiqaResult.Error -> sendEvent(CoursesListUiEvent.ShowMessage(result.error.message))
                else -> sendEvent(CoursesListUiEvent.ShowMessage("تم تحديث كتالوج المقررات بنجاح"))
            }
        }
    }

    private fun downloadCourse(courseId: String) {
        viewModelScope.launch {
            when (val result = downloadCourseUseCase(courseId)) {
                is RtiqaResult.Success -> {
                    sendEvent(CoursesListUiEvent.ShowMessage("تم تحميل المقرر للعمل دون إنترنت"))
                }
                is RtiqaResult.Error -> {
                    sendEvent(CoursesListUiEvent.ShowMessage(result.error.message))
                }
                is RtiqaResult.Loading -> {
                    sendEvent(CoursesListUiEvent.ShowMessage("جاري تحميل المقرر..."))
                }
            }
        }
    }

    private fun createCourse(action: CoursesListUiAction.CreateCourseRequested) {
        val repo = courseRepository ?: return
        if (action.title.isBlank()) {
            sendEvent(CoursesListUiEvent.ShowMessage("عنوان المقرر مطلوب"))
            return
        }
        viewModelScope.launch {
            setState { copy(isCreatingCourse = true) }
            val draft = Course(
                id = "",
                title = action.title.trim(),
                description = action.description.trim(),
                category = action.category.trim().ifBlank { "عام" },
                totalLessons = 0,
                durationMinutes = 60,
                level = action.level.ifBlank { "مبتدئ" },
                titleEn = action.titleEn?.trim()?.ifBlank { null },
                discipline = action.discipline.ifBlank { "GENERAL" },
                programType = action.programType.ifBlank { "SELF_PACED" },
                countryCode = action.countryCode?.trim()?.uppercase()?.ifBlank { null },
                educationSystem = action.educationSystem?.trim()?.ifBlank { null },
                stage = action.stage?.trim()?.ifBlank { null },
                gradeLevel = action.gradeLevel?.trim()?.ifBlank { null },
                semester = action.semester?.trim()?.ifBlank { null },
                languageCode = action.languageCode.trim().lowercase().ifBlank { "ar" },
                licenseType = action.licenseType?.trim()?.ifBlank { null },
                sourceAttribution = action.sourceAttribution?.trim()?.ifBlank { null },
                sourceUrl = action.sourceUrl?.trim()?.ifBlank { null },
                curriculumFrameworkId = action.curriculumFrameworkId?.trim()?.ifBlank { null },
                contentStatus = action.contentStatus.trim().uppercase().ifBlank { "DRAFT" }
            )
            when (val result = repo.createCourseAuthoring(draft)) {
                is RtiqaResult.Success -> {
                    setState { copy(isCreatingCourse = false) }
                    loadCourses()
                    sendEvent(CoursesListUiEvent.ShowMessage("تم إنشاء المقرر بنجاح"))
                }
                is RtiqaResult.Error -> {
                    setState { copy(isCreatingCourse = false) }
                    sendEvent(CoursesListUiEvent.ShowMessage(result.error.message))
                }
                is RtiqaResult.Loading -> {}
            }
        }
    }
}
