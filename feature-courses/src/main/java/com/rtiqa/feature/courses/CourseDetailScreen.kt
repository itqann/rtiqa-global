package com.rtiqa.feature.courses

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rtiqa.core.design.tokens.RdsIcons
import com.rtiqa.core.domain.model.CourseUnit
import com.rtiqa.core.domain.model.Lesson
import com.rtiqa.core.domain.model.ProgramType
import com.rtiqa.core.ui.badge.RdsBadge
import com.rtiqa.core.ui.badge.RdsBadgeType
import com.rtiqa.core.ui.button.RdsOutlinedButton
import com.rtiqa.core.ui.button.RdsPrimaryButton
import com.rtiqa.core.ui.card.RdsCard
import com.rtiqa.core.ui.state.RdsErrorState
import com.rtiqa.core.ui.state.RdsLoadingState
import kotlinx.coroutines.flow.collectLatest

private fun isSafeHttpUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CourseDetailScreen(
    courseId: String,
    viewModel: CourseDetailViewModel,
    onBackClick: () -> Unit,
    onNavigateToLesson: (String) -> Unit,
    onNavigateToQuiz: (String) -> Unit,
    modifier: Modifier = Modifier,
    isArabic: Boolean = true,
    canAuthorCourses: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showAddUnitDialog by remember { mutableStateOf(false) }
    var showAddLessonDialog by remember { mutableStateOf(false) }

    LaunchedEffect(courseId) {
        viewModel.onAction(CourseDetailUiAction.LoadCourseDetail(courseId))
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvent.collectLatest { event ->
            when (event) {
                is CourseDetailUiEvent.ShowToast -> snackbarHostState.showSnackbar(event.message)
                else -> Unit
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.course?.localizedTitle(isArabic)
                            ?: if (isArabic) "تفاصيل المقرر" else "Course Details",
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("back_button")
                    ) {
                        Icon(
                            RdsIcons.Back,
                            contentDescription = if (isArabic) "رجوع" else "Back"
                        )
                    }
                },
                actions = {
                    uiState.course?.let { course ->
                        IconButton(
                            onClick = { viewModel.onAction(CourseDetailUiAction.BookmarkToggled) },
                            modifier = Modifier.testTag("detail_bookmark_button")
                        ) {
                            Icon(
                                imageVector = if (course.isBookmarked) RdsIcons.Bookmark else RdsIcons.BookmarkBorder,
                                contentDescription = if (isArabic) "علامة مرجعية" else "Bookmark",
                                tint = if (course.isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            )
        },
        modifier = modifier.testTag("course_detail_screen")
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                RdsLoadingState(
                    message = if (isArabic) "جاري تحميل تفاصيل المقرر..." else "Loading course details...",
                    modifier = Modifier.padding(innerPadding)
                )
            }
            uiState.errorMessage != null -> {
                RdsErrorState(
                    message = uiState.errorMessage ?: if (isArabic) "حدث خطأ أثناء تحميل المقرر" else "Error loading course",
                    onRetryClick = { viewModel.onAction(CourseDetailUiAction.LoadCourseDetail(courseId)) },
                    modifier = Modifier.padding(innerPadding)
                )
            }
            uiState.course != null -> {
                val course = uiState.course!!
                val isCourseCompleted = course.isFullyCompleted() ||
                    (uiState.lessons.isNotEmpty() && uiState.lessons.all { it.isCompleted })
                val displayProgress = if (isCourseCompleted) 1.0f else course.normalizedProgress()

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Hero metadata card
                    item {
                        RdsCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    RdsBadge(text = course.category, type = RdsBadgeType.INFO)
                                    val programLabel = ProgramType.entries.find { it.code == course.programType }
                                        ?.let { if (isArabic) it.labelAr else it.labelEn } ?: course.programType
                                    RdsBadge(text = programLabel, type = RdsBadgeType.INFO)
                                    if (course.verificationStatus == "VERIFIED") {
                                        RdsBadge(
                                            text = if (isArabic) "محتوى موثق" else "Verified",
                                            type = RdsBadgeType.SUCCESS
                                        )
                                    }
                                    if (course.contentStatus != "PUBLISHED") {
                                        val statusLabel = when (course.contentStatus) {
                                            "DRAFT" -> if (isArabic) "مسودة" else "Draft"
                                            "IN_REVIEW" -> if (isArabic) "قيد المراجعة" else "In Review"
                                            "COMING_SOON" -> if (isArabic) "قريباً" else "Coming Soon"
                                            "ARCHIVED" -> if (isArabic) "مؤرشف" else "Archived"
                                            else -> course.contentStatus
                                        }
                                        RdsBadge(
                                            text = statusLabel,
                                            type = RdsBadgeType.WARNING,
                                            testTag = "course_status_badge"
                                        )
                                    }
                                    if (isCourseCompleted) {
                                        RdsBadge(
                                            text = if (isArabic) "مكتمل" else "Completed",
                                            type = RdsBadgeType.SUCCESS,
                                            testTag = "course_completed_badge"
                                        )
                                    }
                                    if (course.isDownloaded) {
                                        RdsBadge(
                                            text = if (isArabic) "متاح أوفلاين" else "Offline Ready",
                                            type = RdsBadgeType.OFFLINE
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = course.localizedTitle(isArabic),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = course.localizedDescription(isArabic),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                val metaParts = buildList {
                                    course.countryCode?.let { add(it) }
                                    course.educationSystem?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    course.stage?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    course.gradeLevel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    course.semester?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    if (course.targetAgeGroup.isNotBlank() && course.targetAgeGroup != "ALL") {
                                        add(course.targetAgeGroup)
                                    }
                                    if (course.durationMinutes > 0) add(course.getFormattedDuration())
                                }
                                if (metaParts.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = metaParts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (isCourseCompleted) {
                                            if (isArabic) "نسبة الإنجاز: 100% (مكتمل)" else "Progress: 100% (Complete)"
                                        } else {
                                            if (isArabic) "نسبة الإنجاز: ${(displayProgress * 100).toInt()}%"
                                            else "Progress: ${(displayProgress * 100).toInt()}%"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = if (isArabic) "${uiState.lessons.size} دروس" else "${uiState.lessons.size} lessons",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                LinearProgressIndicator(
                                    progress = { displayProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )

                                // Resume learning CTA
                                uiState.resume?.let { resume ->
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Surface(
                                        onClick = { onNavigateToLesson(resume.lastLessonId) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("resume_lesson_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = RdsIcons.Play,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (isArabic) "استأنف من حيث توقفت" else "Resume where you left off",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                                Text(
                                                    text = resume.lastLessonTitle,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    }
                                }

                                if (uiState.isDownloading) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = if (isArabic)
                                            "جاري تحميل المحتوى أوفلاين: ${(uiState.downloadProgress * 100).toInt()}%"
                                        else
                                            "Downloading offline package: ${(uiState.downloadProgress * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { uiState.downloadProgress },
                                        modifier = Modifier.fillMaxWidth().height(6.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!course.isEnrolled && course.contentStatus == "PUBLISHED") {
                                        RdsPrimaryButton(
                                            text = if (isArabic) "التسجيل في المقرر" else "Enroll",
                                            onClick = { viewModel.onAction(CourseDetailUiAction.EnrollClicked) },
                                            modifier = Modifier.weight(1f).testTag("enroll_course_button")
                                        )
                                    }
                                    if (course.isDownloaded) {
                                        RdsOutlinedButton(
                                            text = if (isArabic) "إزالة التحميل" else "Remove Offline",
                                            onClick = { viewModel.onAction(CourseDetailUiAction.DeleteDownloadClicked) },
                                            modifier = Modifier.weight(1f).testTag("remove_download_button")
                                        )
                                    } else if (course.isOfflineDownloadable) {
                                        RdsOutlinedButton(
                                            text = if (isArabic) "تحميل أوفلاين" else "Download Offline",
                                            onClick = { viewModel.onAction(CourseDetailUiAction.DownloadCourseClicked) },
                                            enabled = !uiState.isDownloading,
                                            modifier = Modifier.weight(1f).testTag("download_course_detail_button")
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                RdsPrimaryButton(
                                    text = if (isCourseCompleted) {
                                        if (isArabic) "مراجعة اختبار المقرر" else "Review Course Quiz"
                                    } else {
                                        if (isArabic) "بدء اختبار المقرر" else "Start Course Quiz"
                                    },
                                    onClick = {
                                        viewModel.onAction(CourseDetailUiAction.StartQuizClicked)
                                        onNavigateToQuiz(course.id)
                                    },
                                    leadingIcon = RdsIcons.Quiz,
                                    modifier = Modifier.fillMaxWidth().testTag("start_course_quiz_button")
                                )
                            }
                        }
                    }

                    // OER License / Source Attribution Card
                    if (!course.licenseType.isNullOrBlank() || !course.sourceAttribution.isNullOrBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth().testTag("course_license_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = RdsIcons.Verified,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        course.licenseType?.let {
                                            Text(
                                                text = if (isArabic) "الرخصة: $it" else "License: $it",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        course.sourceAttribution?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (isSafeHttpUrl(course.sourceUrl)) {
                                        IconButton(
                                            onClick = {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(course.sourceUrl!!.trim()))
                                                runCatching { context.startActivity(intent) }
                                            },
                                            modifier = Modifier.testTag("open_course_source_btn")
                                        ) {
                                            Icon(
                                                imageVector = RdsIcons.OpenInNew,
                                                contentDescription = if (isArabic) "فتح المصدر" else "Open source",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Educator authoring controls
                    if (canAuthorCourses) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RdsOutlinedButton(
                                    text = if (isArabic) "+ وحدة" else "+ Unit",
                                    onClick = { showAddUnitDialog = true },
                                    modifier = Modifier.weight(1f).testTag("add_unit_button")
                                )
                                RdsOutlinedButton(
                                    text = if (isArabic) "+ درس" else "+ Lesson",
                                    onClick = { showAddLessonDialog = true },
                                    modifier = Modifier.weight(1f).testTag("add_lesson_button")
                                )
                            }
                        }
                    }

                    // Group lessons by unit when units exist
                    if (uiState.units.isNotEmpty()) {
                        uiState.units.forEach { unit ->
                            val unitLessons = uiState.lessons.filter { it.unitId == unit.id }
                            item(key = "unit_header_${unit.id}") {
                                UnitSectionHeader(unit = unit, lessonCount = unitLessons.size, isArabic = isArabic)
                            }
                            items(unitLessons, key = { it.id }) { lesson ->
                                LessonItemCard(
                                    lesson = lesson,
                                    isArabic = isArabic,
                                    onClick = {
                                        viewModel.onAction(CourseDetailUiAction.LessonClicked(lesson.id))
                                        onNavigateToLesson(lesson.id)
                                    },
                                    onToggleComplete = {
                                        viewModel.onAction(CourseDetailUiAction.MarkLessonCompleted(lesson.id))
                                    }
                                )
                            }
                        }
                        val ungrouped = uiState.lessons.filter { l ->
                            l.unitId.isNullOrBlank() || uiState.units.none { it.id == l.unitId }
                        }
                        if (ungrouped.isNotEmpty()) {
                            item {
                                Text(
                                    text = if (isArabic) "دروس إضافية" else "Additional Lessons",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            items(ungrouped, key = { it.id }) { lesson ->
                                LessonItemCard(
                                    lesson = lesson,
                                    isArabic = isArabic,
                                    onClick = {
                                        viewModel.onAction(CourseDetailUiAction.LessonClicked(lesson.id))
                                        onNavigateToLesson(lesson.id)
                                    },
                                    onToggleComplete = {
                                        viewModel.onAction(CourseDetailUiAction.MarkLessonCompleted(lesson.id))
                                    }
                                )
                            }
                        }
                    } else {
                        item {
                            Text(
                                text = if (isArabic) "دروس المقرر" else "Course Lessons",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        items(uiState.lessons, key = { it.id }) { lesson ->
                            LessonItemCard(
                                lesson = lesson,
                                isArabic = isArabic,
                                onClick = {
                                    viewModel.onAction(CourseDetailUiAction.LessonClicked(lesson.id))
                                    onNavigateToLesson(lesson.id)
                                },
                                onToggleComplete = {
                                    viewModel.onAction(CourseDetailUiAction.MarkLessonCompleted(lesson.id))
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddUnitDialog) {
        var titleAr by remember { mutableStateOf("") }
        var titleEn by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddUnitDialog = false },
            title = { Text(if (isArabic) "إضافة وحدة تعليمية" else "Add Unit") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = titleAr,
                        onValueChange = { titleAr = it },
                        label = { Text(if (isArabic) "اسم الوحدة بالعربية *" else "Arabic Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = titleEn,
                        onValueChange = { titleEn = it },
                        label = { Text(if (isArabic) "اسم الوحدة بالإنجليزية" else "English Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = titleAr.isNotBlank(),
                    onClick = {
                        viewModel.onAction(CourseDetailUiAction.CreateUnitRequested(titleAr, titleEn.ifBlank { null }))
                        showAddUnitDialog = false
                    }
                ) { Text(if (isArabic) "حفظ" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddUnitDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
            }
        )
    }

    if (showAddLessonDialog) {
        var title by remember { mutableStateOf("") }
        var titleEn by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        var lessonType by remember { mutableStateOf("INTERACTIVE") }
        var minutesText by remember { mutableStateOf("15") }
        var selectedUnitId by remember { mutableStateOf<String?>(uiState.units.firstOrNull()?.id) }
        val lessonTypes = listOf("INTERACTIVE", "VIDEO", "AUDIO", "READING", "SIMULATION", "EXERCISE")

        AlertDialog(
            onDismissRequest = { showAddLessonDialog = false },
            title = { Text(if (isArabic) "إضافة درس جديد" else "Add Lesson") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(if (isArabic) "عنوان الدرس *" else "Lesson Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = titleEn,
                        onValueChange = { titleEn = it },
                        label = { Text(if (isArabic) "العنوان بالإنجليزية" else "English Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text(if (isArabic) "محتوى الدرس" else "Lesson Content") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(lessonTypes) { type ->
                            FilterChip(
                                selected = lessonType == type,
                                onClick = { lessonType = type },
                                label = { Text(type) }
                            )
                        }
                    }
                    if (uiState.units.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(uiState.units) { u ->
                                FilterChip(
                                    selected = selectedUnitId == u.id,
                                    onClick = { selectedUnitId = u.id },
                                    label = { Text(u.localizedTitle(isArabic)) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit).take(3) },
                        label = { Text(if (isArabic) "المدة بالدقائق" else "Estimated Minutes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        viewModel.onAction(
                            CourseDetailUiAction.CreateLessonRequested(
                                title = title,
                                titleEn = titleEn.ifBlank { null },
                                content = content,
                                lessonType = lessonType,
                                unitId = selectedUnitId,
                                estimatedMinutes = minutesText.toIntOrNull() ?: 15
                            )
                        )
                        showAddLessonDialog = false
                    }
                ) { Text(if (isArabic) "إضافة" else "Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddLessonDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
            }
        )
    }
}

@Composable
private fun UnitSectionHeader(unit: CourseUnit, lessonCount: Int, isArabic: Boolean) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Text(
            text = "${unit.unitOrder}. ${unit.localizedTitle(isArabic)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = if (isArabic) "$lessonCount دروس في هذه الوحدة" else "$lessonCount lessons in this unit",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun LessonItemCard(
    lesson: Lesson,
    onClick: () -> Unit,
    onToggleComplete: () -> Unit,
    modifier: Modifier = Modifier,
    isArabic: Boolean = true
) {
    val typeIcon = when (lesson.lessonType.uppercase()) {
        "VIDEO" -> RdsIcons.Video
        "AUDIO" -> RdsIcons.Headphones
        "SIMULATION" -> RdsIcons.Science
        "EXERCISE" -> RdsIcons.Quiz
        "READING" -> RdsIcons.Courses
        else -> RdsIcons.Interactive
    }
    RdsCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("lesson_card_${lesson.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = onToggleComplete,
                    modifier = Modifier.testTag("lesson_complete_btn_${lesson.id}")
                ) {
                    Icon(
                        imageVector = if (lesson.isCompleted) RdsIcons.Success else RdsIcons.Check,
                        contentDescription = if (isArabic) "حالة إكمال الدرس" else "Lesson completion status",
                        tint = if (lesson.isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Column {
                    Text(
                        text = lesson.localizedTitle(isArabic),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isArabic)
                                "الدرس ${lesson.order} • ${lesson.estimatedMinutes} د"
                            else
                                "Lesson ${lesson.order} • ${lesson.estimatedMinutes} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        lesson.topicTag?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = "• $it",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = RdsIcons.Forward,
                contentDescription = if (isArabic) "فتح الدرس" else "Open lesson",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
