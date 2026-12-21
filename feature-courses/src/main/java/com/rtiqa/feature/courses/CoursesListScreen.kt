package com.rtiqa.feature.courses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rtiqa.core.design.tokens.RdsIcons
import com.rtiqa.core.domain.model.Course
import com.rtiqa.core.domain.model.CurriculumFramework
import com.rtiqa.core.domain.model.LearningPath
import com.rtiqa.core.domain.model.ProgramType
import com.rtiqa.core.domain.model.SmartRecommendation
import com.rtiqa.core.ui.badge.RdsBadge
import com.rtiqa.core.ui.badge.RdsBadgeType
import com.rtiqa.core.ui.card.RdsCard
import com.rtiqa.core.ui.state.RdsEmptyState
import com.rtiqa.core.ui.state.RdsErrorState
import com.rtiqa.core.ui.state.RdsLoadingState
import kotlinx.coroutines.flow.collectLatest

data class CourseCategoryFilter(val labelAr: String, val labelEn: String, val key: String?)

val COURSE_CATEGORIES = listOf(
    CourseCategoryFilter("الكل", "All", null),
    CourseCategoryFilter("رياضيات", "Math", "Math"),
    CourseCategoryFilter("علوم", "Science", "Science"),
    CourseCategoryFilter("لغات", "Languages", "Languages"),
    CourseCategoryFilter("ذكاء اصطناعي", "AI", "AI"),
    CourseCategoryFilter("برمجة", "Programming", "Programming"),
    CourseCategoryFilter("مهني", "Vocational", "Vocational"),
    CourseCategoryFilter("أمن سيبراني", "Security", "Security")
)

@Composable
fun CoursesListScreen(
    viewModel: CoursesListViewModel,
    onNavigateToDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    isArabic: Boolean = true,
    canAuthorCourses: Boolean = false,
    onOpenCurriculumPreview: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.uiEvent.collectLatest { event ->
            when (event) {
                is CoursesListUiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is CoursesListUiEvent.NavigateToCourseDetail -> Unit
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (canAuthorCourses) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("create_course_fab")
                ) {
                    Icon(
                        imageVector = RdsIcons.Add,
                        contentDescription = if (isArabic) "إنشاء مقرر جديد" else "Create new course"
                    )
                }
            }
        },
        modifier = modifier.testTag("courses_list_screen")
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isArabic) "المقررات والمناهج العالمية" else "Global Courses & Curricula",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (isArabic)
                            "مدرسي • جامعي • مهني • تعلم ذاتي"
                        else
                            "School • University • Vocational • Self-Paced",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { viewModel.onAction(CoursesListUiAction.SyncRequested) },
                    modifier = Modifier.testTag("sync_courses_btn")
                ) {
                    Icon(
                        imageVector = RdsIcons.Refresh,
                        contentDescription = if (isArabic) "مزامنة المقررات" else "Sync courses",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (onOpenCurriculumPreview != null) {
                TextButton(
                    onClick = onOpenCurriculumPreview,
                    modifier = Modifier.fillMaxWidth().testTag("curriculum_body_preview_entry")
                ) {
                    Text(if (isArabic) "جرّب الدروس التفاعلية (جسمي • قانون أوم)" else "Try interactive lessons (My body · Ohm’s law)")
                }
            }

            if (uiState.isSyncing) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.onAction(CoursesListUiAction.SearchQueryChanged(it)) },
                placeholder = {
                    Text(
                        if (isArabic) "ابحث عن مقرر أو مادة أو مهارة..."
                        else "Search courses, subjects, or skills..."
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = RdsIcons.Search,
                        contentDescription = if (isArabic) "بحث" else "Search"
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("course_search_field"),
                shape = RoundedCornerShape(16.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Program Type Selector
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(ProgramType.entries) { program ->
                    val selected = uiState.selectedProgramType == program
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.onAction(CoursesListUiAction.ProgramTypeSelected(program)) },
                        label = {
                            Text(
                                text = if (isArabic) program.labelAr else program.labelEn,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        leadingIcon = if (selected) {
                            { Icon(RdsIcons.School, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("program_chip_${program.code.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Subject + Quick Filters (Bookmarks / Offline)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                item {
                    FilterChip(
                        selected = uiState.bookmarkedOnly,
                        onClick = {
                            viewModel.onAction(CoursesListUiAction.ToggleBookmarkedOnly(!uiState.bookmarkedOnly))
                        },
                        label = { Text(if (isArabic) "المحفوظة" else "Saved") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (uiState.bookmarkedOnly) RdsIcons.Bookmark else RdsIcons.BookmarkBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_bookmarked")
                    )
                }
                item {
                    FilterChip(
                        selected = uiState.downloadedOnly,
                        onClick = {
                            viewModel.onAction(CoursesListUiAction.ToggleDownloadedOnly(!uiState.downloadedOnly))
                        },
                        label = { Text(if (isArabic) "أوفلاين" else "Offline") },
                        leadingIcon = {
                            Icon(
                                imageVector = RdsIcons.Downloaded,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_downloaded")
                    )
                }
                items(COURSE_CATEGORIES) { cat ->
                    val isSelected = uiState.selectedCategory == cat.key
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            viewModel.onAction(CoursesListUiAction.CategoryFilterSelected(cat.key))
                        },
                        label = {
                            Text(
                                text = if (isArabic) cat.labelAr else cat.labelEn,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_${cat.key?.lowercase() ?: "all"}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when {
                uiState.isLoading -> {
                    RdsLoadingState(
                        message = if (isArabic) "جاري تحميل المقررات..." else "Loading courses..."
                    )
                }
                uiState.errorMessage != null -> {
                    RdsErrorState(
                        message = uiState.errorMessage ?: if (isArabic) "تعذر جلب المقررات" else "Failed to load courses",
                        onRetryClick = { viewModel.onAction(CoursesListUiAction.SyncRequested) }
                    )
                }
                else -> {
                    val activeCourse = uiState.courses.firstOrNull {
                        it.isEnrolled && it.normalizedProgress() in 0.01f..0.99f
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Continue Learning Banner (only when real active progress exists)
                        if (activeCourse != null) {
                            item {
                                ContinueLearningCard(
                                    course = activeCourse,
                                    isArabic = isArabic,
                                    onClick = { onNavigateToDetail(activeCourse.id) }
                                )
                            }
                        }

                        // Global Curriculum Frameworks Directory (honest availability)
                        if (uiState.frameworks.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = if (isArabic) "دليل المناهج العالمية" else "Global Curriculum Frameworks",
                                    isArabic = isArabic
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(uiState.frameworks, key = { it.id }) { fw ->
                                        CurriculumFrameworkCard(fw = fw, isArabic = isArabic)
                                    }
                                }
                            }
                        }

                        // Structured Learning Paths (only real backend records)
                        if (uiState.learningPaths.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = if (isArabic) "المسارات التعليمية المتدرجة" else "Structured Learning Paths",
                                    isArabic = isArabic
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(uiState.learningPaths, key = { it.id }) { path ->
                                        LearningPathCard(
                                            path = path,
                                            isArabic = isArabic,
                                            onClick = {
                                                path.courseIds.firstOrNull()?.let(onNavigateToDetail)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Smart Recommendations (only real backend records)
                        if (uiState.recommendations.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = if (isArabic) "مقترح لك" else "Recommended for You",
                                    isArabic = isArabic
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(uiState.recommendations, key = { it.id }) { rec ->
                                        RecommendationCard(
                                            rec = rec,
                                            isArabic = isArabic,
                                            onClick = { onNavigateToDetail(rec.courseId) }
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            SectionHeader(
                                title = if (isArabic)
                                    "المقررات المتاحة (${uiState.courses.size})"
                                else
                                    "Available Courses (${uiState.courses.size})",
                                isArabic = isArabic
                            )
                        }

                        if (uiState.courses.isEmpty()) {
                            item {
                                RdsEmptyState(
                                    title = if (isArabic) "لا توجد مقررات مطابقة" else "No matching courses",
                                    description = if (isArabic)
                                        "جرّب تغيير الفلاتر أو المزامنة لجلب أحدث المقررات المعتمدة."
                                    else
                                        "Try adjusting filters or syncing to fetch the latest verified courses."
                                )
                            }
                        } else {
                            items(uiState.courses, key = { it.id }) { course ->
                                CourseListItemCard(
                                    course = course,
                                    isArabic = isArabic,
                                    onClick = {
                                        viewModel.onAction(CoursesListUiAction.CourseClicked(course.id))
                                        onNavigateToDetail(course.id)
                                    },
                                    onToggleBookmark = {
                                        viewModel.onAction(
                                            CoursesListUiAction.BookmarkToggled(course.id, !course.isBookmarked)
                                        )
                                    },
                                    onDownloadRequest = {
                                        viewModel.onAction(
                                            CoursesListUiAction.DownloadCourseRequested(course.id)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateCourseAuthoringDialog(
            isArabic = isArabic,
            isSubmitting = uiState.isCreatingCourse,
            frameworks = uiState.frameworks,
            onDismiss = { showCreateDialog = false },
            onSubmit = { req ->
                viewModel.onAction(req)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String, isArabic: Boolean) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun ContinueLearningCard(
    course: Course,
    isArabic: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("continue_learning_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = RdsIcons.Play,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(32.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isArabic) "استكمال التعلم" else "Continue Learning",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
                Text(
                    text = course.localizedTitle(isArabic),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { course.normalizedProgress() },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
private fun CurriculumFrameworkCard(
    fw: CurriculumFramework,
    isArabic: Boolean
) {
    RdsCard(
        modifier = Modifier
            .width(240.dp)
            .testTag("framework_card_${fw.code.lowercase()}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = RdsIcons.Globe,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                RdsBadge(
                    text = when {
                        fw.isAvailable -> if (isArabic) "متاح (${fw.publishedCoursesCount})" else "Available (${fw.publishedCoursesCount})"
                        fw.availabilityStatus == "IN_REVIEW" -> if (isArabic) "قيد المراجعة" else "In Review"
                        else -> if (isArabic) "قريباً" else "Coming Soon"
                    },
                    type = if (fw.isAvailable) RdsBadgeType.SUCCESS else RdsBadgeType.WARNING
                )
            }
            Text(
                text = fw.localizedTitle(isArabic),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = fw.localizedDescription(isArabic),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fw.countryCode?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = fw.stage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LearningPathCard(
    path: LearningPath,
    isArabic: Boolean,
    onClick: () -> Unit
) {
    RdsCard(
        onClick = onClick,
        modifier = Modifier
            .width(230.dp)
            .testTag("learning_path_card_${path.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RdsBadge(text = path.targetLevel, type = RdsBadgeType.INFO)
            Text(
                text = if (isArabic) path.title else path.titleEn?.takeIf { it.isNotBlank() } ?: path.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isArabic) path.description else path.descriptionEn?.takeIf { it.isNotBlank() } ?: path.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isArabic)
                    "${path.totalCourses} مقررات • ${path.estimatedTotalHours} ساعة"
                else
                    "${path.totalCourses} courses • ${path.estimatedTotalHours}h",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun RecommendationCard(
    rec: SmartRecommendation,
    isArabic: Boolean,
    onClick: () -> Unit
) {
    RdsCard(
        onClick = onClick,
        modifier = Modifier
            .width(220.dp)
            .testTag("recommendation_card_${rec.courseId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RdsBadge(
                    text = rec.level?.takeIf { it.isNotBlank() } ?: if (isArabic) "مقترح" else "Suggested",
                    type = RdsBadgeType.INFO
                )
                if (rec.confidenceScore > 0f) {
                    Text(
                        text = "${(rec.confidenceScore * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = if (isArabic) rec.titleAr?.takeIf { it.isNotBlank() } ?: rec.courseTitle
                    else rec.titleEn?.takeIf { it.isNotBlank() } ?: rec.courseTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isArabic) rec.reasonAr?.takeIf { it.isNotBlank() } ?: rec.reasonText
                    else rec.reasonEn?.takeIf { it.isNotBlank() } ?: rec.reasonText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CourseListItemCard(
    course: Course,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onDownloadRequest: () -> Unit,
    modifier: Modifier = Modifier,
    isArabic: Boolean = true
) {
    RdsCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("course_card_${course.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RdsBadge(text = course.category, type = RdsBadgeType.INFO)
                        if (course.verificationStatus == "VERIFIED") {
                            RdsBadge(
                                text = if (isArabic) "موثق" else "Verified",
                                type = RdsBadgeType.SUCCESS
                            )
                        }
                        if (course.contentStatus != "PUBLISHED") {
                            RdsBadge(
                                text = if (isArabic) "مسودة / قريباً" else course.contentStatus,
                                type = RdsBadgeType.WARNING
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = course.localizedTitle(isArabic),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.testTag("bookmark_course_btn_${course.id}")
                ) {
                    Icon(
                        imageVector = if (course.isBookmarked) RdsIcons.Bookmark else RdsIcons.BookmarkBorder,
                        contentDescription = if (isArabic) "حفظ المقرر" else "Bookmark course",
                        tint = if (course.isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = course.localizedDescription(isArabic),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Hierarchy & License strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val programLabel = ProgramType.entries.find { it.code == course.programType }
                    ?.let { if (isArabic) it.labelAr else it.labelEn } ?: course.programType
                Text(
                    text = programLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                course.countryCode?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                course.licenseType?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pct = (course.normalizedProgress() * 100).toInt()
                Text(
                    text = if (course.isFullyCompleted()) {
                        if (isArabic) "مكتمل 100%" else "100% Complete"
                    } else {
                        if (isArabic) "التقدم: $pct% • ${course.totalLessons} دروس"
                        else "Progress: $pct% • ${course.totalLessons} lessons"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (course.isDownloaded) {
                        RdsBadge(
                            text = if (isArabic) "متاح أوفلاين" else "Offline",
                            type = RdsBadgeType.OFFLINE
                        )
                    } else if (course.isOfflineDownloadable) {
                        IconButton(
                            onClick = onDownloadRequest,
                            modifier = Modifier.testTag("download_course_btn_${course.id}")
                        ) {
                            Icon(
                                imageVector = RdsIcons.Download,
                                contentDescription = if (isArabic) "تحميل للعمل بدون إنترنت" else "Download for offline use",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            LinearProgressIndicator(
                progress = { course.normalizedProgress() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun CreateCourseAuthoringDialog(
    isArabic: Boolean,
    isSubmitting: Boolean,
    frameworks: List<CurriculumFramework>,
    onDismiss: () -> Unit,
    onSubmit: (CoursesListUiAction.CreateCourseRequested) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var titleEn by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Math") }
    var programType by remember { mutableStateOf("SCHOOL") }
    var contentStatus by remember { mutableStateOf("DRAFT") }
    var level by remember { mutableStateOf(if (isArabic) "مبتدئ" else "Beginner") }
    var countryCode by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var gradeLevel by remember { mutableStateOf("") }
    var licenseType by remember { mutableStateOf("CC BY 4.0") }
    var sourceAttribution by remember { mutableStateOf("") }
    var sourceUrl by remember { mutableStateOf("") }
    var selectedFrameworkId by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isArabic) "إضافة مقرر تعليمي" else "Create Course") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (isArabic) "عنوان المقرر *" else "Title *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("author_course_title_input")
                )
                OutlinedTextField(
                    value = titleEn,
                    onValueChange = { titleEn = it },
                    label = { Text(if (isArabic) "العنوان بالإنجليزية" else "English Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(if (isArabic) "الوصف" else "Description") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(if (isArabic) "التخصص / المادة" else "Category / Subject") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ProgramType.entries.filter { it != ProgramType.ALL }) { type ->
                        FilterChip(
                            selected = programType == type.code,
                            onClick = { programType = type.code },
                            label = { Text(if (isArabic) type.labelAr else type.labelEn) }
                        )
                    }
                }
                OutlinedTextField(
                    value = level,
                    onValueChange = { level = it },
                    label = { Text(if (isArabic) "المستوى" else "Level") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countryCode,
                        onValueChange = { countryCode = it.take(2).uppercase() },
                        label = { Text(if (isArabic) "الدولة (ISO)" else "Country") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = stage,
                        onValueChange = { stage = it },
                        label = { Text(if (isArabic) "المرحلة" else "Stage") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = gradeLevel,
                    onValueChange = { gradeLevel = it },
                    label = { Text(if (isArabic) "الصف / المستوى الدراسي" else "Grade Level") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = licenseType,
                    onValueChange = { licenseType = it },
                    label = { Text(if (isArabic) "الرخصة (مثال: CC BY 4.0)" else "License") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sourceAttribution,
                    onValueChange = { sourceAttribution = it },
                    label = { Text(if (isArabic) "المصدر / الإسناد" else "Source Attribution") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sourceUrl,
                    onValueChange = { sourceUrl = it },
                    label = { Text(if (isArabic) "رابط المصدر (https://...)" else "Source URL (https://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (isArabic) "حالة النشر" else "Publication Status",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val statuses = listOf(
                        "DRAFT" to (if (isArabic) "مسودة" else "Draft"),
                        "IN_REVIEW" to (if (isArabic) "قيد المراجعة" else "In Review"),
                        "PUBLISHED" to (if (isArabic) "منشور" else "Published")
                    )
                    items(statuses) { (code, label) ->
                        FilterChip(
                            selected = contentStatus == code,
                            onClick = { contentStatus = code },
                            label = { Text(label) }
                        )
                    }
                }
                if (frameworks.isNotEmpty()) {
                    Text(
                        text = if (isArabic) "ربط بإطار منهج (اختياري)" else "Link Curriculum Framework (optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(frameworks) { fw ->
                            FilterChip(
                                selected = selectedFrameworkId == fw.id,
                                onClick = {
                                    selectedFrameworkId = if (selectedFrameworkId == fw.id) null else fw.id
                                },
                                label = { Text(fw.code) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && !isSubmitting,
                onClick = {
                    onSubmit(
                        CoursesListUiAction.CreateCourseRequested(
                            title = title,
                            titleEn = titleEn.ifBlank { null },
                            description = description,
                            category = category,
                            discipline = category.uppercase(),
                            programType = programType,
                            level = level,
                            countryCode = countryCode.ifBlank { null },
                            stage = stage.ifBlank { null },
                            gradeLevel = gradeLevel.ifBlank { null },
                            licenseType = licenseType.ifBlank { null },
                            sourceAttribution = sourceAttribution.ifBlank { null },
                            contentStatus = contentStatus,
                            sourceUrl = sourceUrl.ifBlank { null },
                            curriculumFrameworkId = selectedFrameworkId
                        )
                    )
                },
                modifier = Modifier.testTag("submit_create_course_btn")
            ) {
                Text(
                    when (contentStatus) {
                        "PUBLISHED" -> if (isArabic) "نشر المقرر" else "Publish"
                        "IN_REVIEW" -> if (isArabic) "إرسال للمراجعة" else "Submit for Review"
                        else -> if (isArabic) "حفظ كمسودة" else "Save Draft"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isArabic) "إلغاء" else "Cancel")
            }
        }
    )
}
