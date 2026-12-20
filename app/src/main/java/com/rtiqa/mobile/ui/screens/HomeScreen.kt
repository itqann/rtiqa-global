package com.rtiqa.mobile.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.mobile.R
import com.rtiqa.mobile.domain.model.Course
import com.rtiqa.mobile.domain.model.UserProfile
import com.rtiqa.mobile.ui.components.CourseCard
import com.rtiqa.mobile.ui.components.XpCoinChip

import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.LinearProgressIndicator

@Composable
fun HomeScreen(
    userProfile: UserProfile,
    courses: List<Course>,
    enrolledCourses: List<Course> = emptyList(),
    completedLessonsCount: Int = 0,
    passedQuizzesCount: Int = 0,
    onCourseClick: (String) -> Unit,
    onLessonClick: (String) -> Unit = {},
    onNavigate: (String) -> Unit,
    onToggleBookmark: (String, Boolean) -> Unit,
    onToggleDownload: (String, Boolean) -> Unit,
    onToggleLanguage: () -> Unit,
    isArabic: Boolean = true,
    modifier: Modifier = Modifier
) {
    var showNotificationsDialog by remember { mutableStateOf(false) }

    // Enrolled courses list or fallback to courses marked as enrolled
    val activeEnrolledCourses = if (enrolledCourses.isNotEmpty()) enrolledCourses else courses.filter { it.isEnrolled }
    val continueCourse = activeEnrolledCourses.firstOrNull() ?: courses.firstOrNull()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("student_dashboard_screen")
    ) {
        item {
            Spacer(modifier = Modifier.height(16.dp))

            // 1. Top Profile & Student Header Section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("student_profile_header"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_ai_tutor_avatar_1785095337393),
                            contentDescription = "الصورة الشخصية للطالب",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Text(
                            text = if (isArabic) "مرحباً، ${userProfile.name} 👋" else "Welcome, ${userProfile.name} 👋",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isArabic) "المستوى ${userProfile.level} • طالب متميز" else "Level ${userProfile.level} • Star Student",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onNavigate("ai_tutor") },
                        modifier = Modifier.testTag("ai_tutor_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "المعلم الذكي",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(
                        onClick = { showNotificationsDialog = true },
                        modifier = Modifier.testTag("notifications_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = "الإشعارات",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(
                        onClick = onToggleLanguage,
                        modifier = Modifier.testTag("lang_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = "تغيير اللغة",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(
                        onClick = { onNavigate("settings") },
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "الإعدادات",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // XP, Coins & Streak Bar
            XpCoinChip(
                xp = userProfile.xp,
                coins = userProfile.coins,
                streak = userProfile.streakDays,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Last Activity Badge Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("last_activity_card"),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = "آخر نشاط",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "آخر نشاط: أكملت درس الخلايا العصبية بنجاح • منذ 15 دقيقة"
                        else "Last Activity: Completed Neural Networks lesson • 15m ago",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (isArabic) "تعلّم من الصفر" else "Learn from scratch",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(8.dp))
            com.rtiqa.mobile.ui.games.garden.GardenEntry(isArabic) {
                onNavigate("play_and_learn")
            }
            Spacer(modifier = Modifier.height(16.dp))

            // Games & Brain Challenges Hub Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onNavigate("games_hub") }
                    .testTag("games_hub_banner_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF4F46E5))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "🎮 ألعاب التفكير والتدريب الذهني" else "🎮 Brain Games & Mental Training",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isArabic) "اكتشف الحروف والعدّ والرسم، أو تحدَّ نفسك في الحساب والذاكرة!"
                            else "Explore letters, counting and drawing, or try math and memory challenges!",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { onNavigate("games_hub") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isArabic) "العب الآن" else "Play Now",
                            color = Color(0xFF4F46E5),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Challenges & Skills Hub Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onNavigate("challenges_hub") }
                    .testTag("challenges_hub_banner_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D9488))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "🏆 التحديات والمهارات الشخصية" else "🏆 Personal Challenges & Skills",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isArabic) "أنجز التحديات اليومية والأسبوعية وارتق بمستوى مهاراتك المعرفية!"
                            else "Complete daily & weekly challenges and level up your cognitive skills!",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { onNavigate("challenges_hub") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isArabic) "استعرض" else "Explore",
                            color = Color(0xFF0D9488),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Tournaments & Global Competitions Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onNavigate("tournaments_hub") }
                    .testTag("tournaments_hub_banner_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFD97706))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "🌍 البطولات والمسابقات العالمية" else "🌍 Global Tournaments & Cups",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isArabic) "شارك في كأس المنطق وتحدَّ مهاراتك في حل المشكلات."
                            else "Join the Logic Cup and test your problem-solving skills.",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { onNavigate("tournaments_hub") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isArabic) "تنافس الآن" else "Compete now",
                            color = Color(0xFFD97706),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 1.5. Structured Learning Paths Carousel (المسارات التعليمية المتدرجة)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.School,
                        contentDescription = "المسارات التعليمية",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isArabic) "المسارات التعليمية المتدرجة 🚀" else "Progressive Learning Tracks 🚀",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("section_learning_paths_header")
                    )
                }

                Text(
                    text = if (isArabic) "عرض الكل" else "View All",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onNavigate("courses") }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.testTag("learning_paths_row")
            ) {
                item {
                    LearningPathCard(
                        title = if (isArabic) "مسار الذكاء الاصطناعي وخوارزميات المستقبل" else "AI & Future Algorithms Track",
                        level = if (isArabic) "مبتدئ إلى متقدم • 4 مقررات" else "Beginner to Advanced • 4 Courses",
                        duration = if (isArabic) "32 ساعة تدريبية" else "32 Total Hours",
                        disciplines = if (isArabic) "البرمجة والذكاء الاصطناعي" else "AI & Programming",
                        icon = Icons.Default.Psychology,
                        accentColor = Color(0xFF4F46E5),
                        onClick = { onNavigate("courses") }
                    )
                }
                item {
                    LearningPathCard(
                        title = if (isArabic) "مسار الأولمبياد والرياضيات الذهنية الفائقة" else "Olympiad & Mental Math Master Track",
                        level = if (isArabic) "متوسط إلى متقدم • 3 مقررات" else "Intermediate to Advanced • 3 Courses",
                        duration = if (isArabic) "24 ساعة تدريبية" else "24 Total Hours",
                        disciplines = if (isArabic) "الرياضيات والمنطق" else "Math & Logic",
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        accentColor = Color(0xFF0D9488),
                        onClick = { onNavigate("courses") }
                    )
                }
                item {
                    LearningPathCard(
                        title = if (isArabic) "مسار التفكير المنطقي وحل المشكلات" else "Logical Thinking & Problem Solving",
                        level = if (isArabic) "جميع الفئات • 3 مقررات" else "All Levels • 3 Courses",
                        duration = if (isArabic) "18 ساعة تدريبية" else "18 Total Hours",
                        disciplines = if (isArabic) "المنطق والعلوم" else "Logic & Sciences",
                        icon = Icons.Default.Lightbulb,
                        accentColor = Color(0xFFD97706),
                        onClick = { onNavigate("courses") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 2. Resume & Continue Learning Section (قسم: استئناف التعلم من آخر نقطة)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isArabic) "استئناف التعلم من آخر نقطة ⏱️" else "Resume Learning from Last Point ⏱️",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("section_continue_learning_header")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            continueCourse?.let { course ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onCourseClick(course.id) }
                        .testTag("continue_learning_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val courseProgress = if (course.progressPercent > 1.0f) {
                            (course.progressPercent / 100f).coerceIn(0f, 1f)
                        } else {
                            course.progressPercent.coerceIn(0f, 1f)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Videocam,
                                        contentDescription = "فيديو وتفاعلي",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (isArabic) course.titleAr.ifBlank { course.title } else course.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = if (isArabic) "مستوى: ${course.level} • ${course.category}" else "Level: ${course.level} • ${course.category}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = if (courseProgress >= 1.0f) {
                                    if (isArabic) "%100 (مكتمل)" else "100% (Completed)"
                                } else {
                                    if (isArabic) "%${(courseProgress * 100).toInt()}" else "${(courseProgress * 100).toInt()}%"
                                },
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 13.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (courseProgress >= 1.0f) {
                                if (isArabic) "🎉 تم إكمال جميع دروس هذا المقرر بنجاح!" else "🎉 All lessons in this course completed!"
                            } else {
                                if (isArabic) course.descriptionAr.ifBlank { course.description }
                                else course.description
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Multimedia & skills tags
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isArabic) "🎥 مرئي وتفاعلي" else "🎥 Interactive Video",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isArabic) "🎯 +35 XP مهارات" else "🎯 +35 XP Skills",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { courseProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.primary
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (course.id == "c_ai_101") {
                                    onLessonClick("l_ai_1")
                                } else {
                                    onCourseClick(course.id)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("continue_learning_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(imageVector = Icons.Default.PlayArrow, contentDescription = "متابعة")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (courseProgress >= 1.0f) {
                                    if (isArabic) "مراجعة المقرر ➔" else "Review Course ➔"
                                } else {
                                    if (isArabic) "استئناف التعلم ➔" else "Continue Learning ➔"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 2.5 Smart Recommendations & Skill Mastery Section (التوصيات الذكية وتطوير المهارات)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_recommendations_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "توصيات ذكية",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "توصيات مخصصة وتطوير المهارات 💡" else "Adaptive Recommendations & Skills 💡",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Text(
                            text = if (isArabic) "تطابق 98%" else "98% Match",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isArabic) "استناداً إلى أدائك المتميز في اختبارات التفكير الخوارزمي، نقترح عليك دراسة: 'خوارزميات البحث والاستدلال الذكي'."
                        else "Based on your high score in algorithmic reasoning, we recommend: 'Search Algorithms & Intelligent Inference'.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Mini skill mastery bars
                    SkillMasteryBar(
                        name = if (isArabic) "التفكير المنطقي والخوارزمي" else "Logical & Algorithmic Thinking",
                        percent = 0.88f,
                        color = Color(0xFF3B82F6)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SkillMasteryBar(
                        name = if (isArabic) "الحساب الذهني السريع" else "Mental Arithmetic Speed",
                        percent = 0.94f,
                        color = Color(0xFF10B981)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SkillMasteryBar(
                        name = if (isArabic) "معمارية الشبكات العصبية" else "Neural Networks Architecture",
                        percent = 0.76f,
                        color = Color(0xFF8B5CF6)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Statistics Section (قسم: الإحصائيات)
            Text(
                text = if (isArabic) "إحصائيات الإنجاز 📊" else "Learning Statistics 📊",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("section_statistics_header")
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("statistics_grid_row_1"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    title = if (isArabic) "المقررات" else "Enrolled",
                    value = "${activeEnrolledCourses.size}",
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    accentColor = Color(0xFF3B82F6),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = if (isArabic) "الدروس المكتملة" else "Completed Lessons",
                    value = "${completedLessonsCount.coerceAtLeast(1)}",
                    icon = Icons.Default.PlayArrow,
                    accentColor = Color(0xFF10B981),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = if (isArabic) "الاختبارات المجتازة" else "Passed Quizzes",
                    value = "${passedQuizzesCount.coerceAtLeast(1)}",
                    icon = Icons.Default.Quiz,
                    accentColor = Color(0xFFF59E0B),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("statistics_grid_row_2"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    title = if (isArabic) "إجمالي XP" else "Total XP",
                    value = "${userProfile.xp}",
                    icon = Icons.Default.Star,
                    accentColor = Color(0xFF8B5CF6),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = if (isArabic) "الأيام المتتالية" else "Streak Days",
                    value = "${userProfile.streakDays} أيام",
                    icon = Icons.Default.LocalFireDepartment,
                    accentColor = Color(0xFFEF4444),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4. Enrolled Courses Section (قسم: المقررات المسجل بها)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isArabic) "المقررات المسجل بها (${activeEnrolledCourses.size})" else "Enrolled Courses (${activeEnrolledCourses.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("section_enrolled_courses_header")
                )

                Text(
                    text = stringResource(R.string.see_all),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onNavigate("courses") }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        // Display Enrolled Courses list
        items(activeEnrolledCourses) { course ->
            CourseCard(
                course = course,
                onClick = { onCourseClick(course.id) },
                onToggleBookmark = { onToggleBookmark(course.id, course.isBookmarked) },
                onToggleDownload = { onToggleDownload(course.id, course.isDownloaded) },
                isArabic = isArabic,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }

        item {
            Spacer(modifier = Modifier.height(16.dp))

            // 5. Achievements Section (قسم: الإنجازات)
            Text(
                text = if (isArabic) "الأوسمة والإنجازات 🏆" else "Achievements & Badges 🏆",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("section_achievements_header")
            )

            Spacer(modifier = Modifier.height(10.dp))

            AchievementItem(
                title = if (isArabic) "رائد الذكاء الاصطناعي 🤖" else "AI Pioneer 🤖",
                desc = if (isArabic) "إكمال أول وحدة في التعلم العميق والشبكات العصبية" else "Completed first module in Deep Learning",
                reward = "+200 XP",
                unlocked = true
            )
            AchievementItem(
                title = if (isArabic) "المتعلم المواظب 🔥" else "Consistent Learner 🔥",
                desc = if (isArabic) "المواظبة على الدراسة لمدة 3 أيام متتالية" else "Maintain 3 consecutive learning days",
                reward = "+150 XP",
                unlocked = true
            )
            AchievementItem(
                title = if (isArabic) "خبير الاختبارات 🎯" else "Quiz Master 🎯",
                desc = if (isArabic) "اجتياز جميع اختبارات الدروس بعلامة كاملة" else "Pass all lesson quizzes with 100% score",
                reward = "+300 XP",
                unlocked = true
            )

            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    if (showNotificationsDialog) {
        AlertDialog(
            onDismissRequest = { showNotificationsDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = "الإشعارات",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "التنبيهات والإشعارات", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NotificationCard(
                        title = "تمت المزامنة أوتوماتيكياً 🔄",
                        time = "منذ 5 دقائق",
                        desc = "تم حفظ جميع تقدمك واختباراتك في قاعدة البيانات المحلية والسحابية بنجاح."
                    )

                }
            },
            confirmButton = {
                Button(
                    onClick = { showNotificationsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("تم القراءة")
                }
            }
        )
    }
}

@Composable
fun StatCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.testTag("stat_card_${title}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = title,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}



@Composable
fun QuickActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    bgColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun NotificationCard(title: String, time: String, desc: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(text = time, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun LearningPathCard(
    title: String,
    level: String,
    duration: String,
    disciplines: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(260.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .testTag("learning_path_card_${title.take(10)}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentColor.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = disciplines,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor
                    )
                    Text(
                        text = duration,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 20.sp,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = level,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SkillMasteryBar(
    name: String,
    percent: Float,
    color: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = name, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(text = "${(percent * 100).toInt()}%", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color)
        }
        Spacer(modifier = Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { percent.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = color
        )
    }
}
