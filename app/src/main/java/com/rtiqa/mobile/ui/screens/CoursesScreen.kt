package com.rtiqa.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rtiqa.mobile.domain.model.Course
import com.rtiqa.mobile.domain.model.CourseCategory
import com.rtiqa.mobile.ui.components.CourseCard

import androidx.compose.ui.res.stringResource
import com.rtiqa.mobile.R

@Composable
fun CoursesScreen(
    courses: List<Course>,
    selectedCategory: CourseCategory,
    searchQuery: String,
    onCategorySelect: (CourseCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCourseClick: (String) -> Unit,
    onToggleBookmark: (String, Boolean) -> Unit,
    onToggleDownload: (String, Boolean) -> Unit,
    isArabic: Boolean = true,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.courses_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "بحث") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("course_search_input"),
            shape = RoundedCornerShape(16.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Categories Filter Bar
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            items(CourseCategory.values()) { category ->
                val isSelected = category == selectedCategory
                FilterChip(
                    selected = isSelected,
                    onClick = { onCategorySelect(category) },
                    label = {
                        Text(
                            text = if (isArabic) category.displayNameAr else category.displayName,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    modifier = Modifier.testTag("filter_chip_${category.name}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Library & Bookmarks Quick Filter Row
        var showOnlyBookmarked by remember { mutableStateOf(false) }
        var showOnlyDownloaded by remember { mutableStateOf(false) }

        androidx.compose.foundation.layout.Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = showOnlyBookmarked,
                onClick = {
                    showOnlyBookmarked = !showOnlyBookmarked
                    if (showOnlyBookmarked) showOnlyDownloaded = false
                },
                label = {
                    Text(
                        text = if (isArabic) "⭐ المفضلة" else "⭐ Bookmarked",
                        fontWeight = if (showOnlyBookmarked) FontWeight.Bold else FontWeight.Normal
                    )
                },
                modifier = Modifier.testTag("filter_bookmarked_chip")
            )
            FilterChip(
                selected = showOnlyDownloaded,
                onClick = {
                    showOnlyDownloaded = !showOnlyDownloaded
                    if (showOnlyDownloaded) showOnlyBookmarked = false
                },
                label = {
                    Text(
                        text = if (isArabic) "📥 المحملة أوفلاين" else "📥 Downloaded",
                        fontWeight = if (showOnlyDownloaded) FontWeight.Bold else FontWeight.Normal
                    )
                },
                modifier = Modifier.testTag("filter_downloaded_chip")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        val displayedCourses = courses.filter { course ->
            val matchesBookmark = !showOnlyBookmarked || course.isBookmarked
            val matchesDownload = !showOnlyDownloaded || course.isDownloaded
            matchesBookmark && matchesDownload
        }

        if (displayedCourses.isEmpty()) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text(
                    text = if (isArabic) "لم يتم العثور على مقررات مطابقة للفلتر المحدد" else "No courses found matching the selected filter",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                items(displayedCourses) { course ->
                    CourseCard(
                        course = course,
                        onClick = { onCourseClick(course.id) },
                        onToggleBookmark = { onToggleBookmark(course.id, course.isBookmarked) },
                        onToggleDownload = { onToggleDownload(course.id, course.isDownloaded) },
                        isArabic = isArabic,
                        modifier = Modifier.padding(bottom = 14.dp)
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(80.dp))
                }
            }
        }
    }
}
