package com.rtiqa.mobile.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.mobile.ui.games.garden.GardenEntry

data class GameItem(
    val type: GameType,
    val titleAr: String,
    val titleEn: String,
    val descAr: String,
    val descEn: String,
    val icon: ImageVector,
    val categoryAr: String,
    val categoryEn: String
)

@Composable
fun GamesHubScreen(
    viewModel: GamesViewModel,
    onOpenGarden: () -> Unit,
    isArabic: Boolean,
    onBack: () -> Unit,
    onLaunchGame: (GameType, GameDifficulty, AgeGroup) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    GamesHubContent(
        uiState = uiState,
        isArabic = isArabic,
        onBack = onBack,
        onSelectAgeGroup = { viewModel.setAgeGroup(it) },
        onSelectDifficulty = { viewModel.setDifficulty(it) },
        onClearLastSubmission = { viewModel.clearLastSubmissionResult() },
        onLaunchGame = onLaunchGame,
        onOpenGarden = onOpenGarden,
        onSyncNow = { viewModel.syncNow() }
    )
}

@Composable
fun GamesHubContent(
    uiState: GamesUiState,
    isArabic: Boolean,
    onBack: () -> Unit,
    onSelectAgeGroup: (AgeGroup) -> Unit,
    onSelectDifficulty: (GameDifficulty) -> Unit,
    onClearLastSubmission: () -> Unit,
    onLaunchGame: (GameType, GameDifficulty, AgeGroup) -> Unit,
    onSyncNow: () -> Unit = {},
    onOpenGarden: () -> Unit = {}
) {
    var selectedGameType by remember { mutableStateOf<GameType?>(null) }
    var showDifficultyDialog by remember { mutableStateOf(false) }

    val games = remember {
        listOf(
            GameItem(
                type = GameType.MATH_SPEED,
                titleAr = "سرعة الرياضيات والحساب",
                titleEn = "Math Speed & Arithmetic",
                descAr = "عمليات ذهنية متدرجة من الحساب الأساسي حتى المعادلات والجذور وفق الفئة العمرية.",
                descEn = "Mental arithmetic scaled by age from core operations to algebra and roots.",
                icon = Icons.Default.Calculate,
                categoryAr = "رياضيات ومرونة رقمية",
                categoryEn = "Math & Number Agility"
            ),
            GameItem(
                type = GameType.MEMORY_MATRIX,
                titleAr = "ذاكرة المفاهيم والتركيز",
                titleEn = "Memory & Focus Matrix",
                descAr = "ربط المفاهيم العلمية والبصرية مع مرحلة استعراض قصيرة وحقائق تعليمية فورية.",
                descEn = "Match educational concepts after a timed preview with instant learning facts.",
                icon = Icons.Default.Psychology,
                categoryAr = "ذاكرة عاملة وتركيز",
                categoryEn = "Working Memory & Focus"
            ),
            GameItem(
                type = GameType.LOGIC_PUZZLE,
                titleAr = "التسلسل المنطقي والألغاز",
                titleEn = "Logic Puzzles & Sequences",
                descAr = "أنماط عددية وبصرية وقياس منطقي وتفكير خوارزمي مع تلميحات وشروحات دقيقة.",
                descEn = "Numeric patterns, syllogisms, and algorithmic reasoning with guided hints.",
                icon = Icons.Default.Extension,
                categoryAr = "منطق واستدلال",
                categoryEn = "Logic & Reasoning"
            ),
            GameItem(
                type = GameType.WORD_VOCAB,
                titleAr = "تفكيك الكلمات والمصطلحات",
                titleEn = "STEM Vocab & Word Lab",
                descAr = "فك شيفرة المصطلحات العلمية واللغوية بالعربية والإنجليزية مع تعريفاتها.",
                descEn = "Unscramble Arabic and English scientific vocabulary with clear definitions.",
                icon = Icons.Default.Language,
                categoryAr = "لغات ومعجم علمي",
                categoryEn = "Languages & STEM Vocab"
            ),
            GameItem(
                type = GameType.SCIENCE_TRIVIA,
                titleAr = "مختبر العلوم والمعرفة",
                titleEn = "Science & Knowledge Lab",
                descAr = "تحديات معرفية في الفيزياء والكيمياء والأحياء والفضاء والحوسبة مع شرح علمي.",
                descEn = "Challenges across physics, chemistry, biology, space, and computing.",
                icon = Icons.Default.Science,
                categoryAr = "علوم واكتشاف",
                categoryEn = "Science & Discovery"
            )
        )
    }

    if (showDifficultyDialog && selectedGameType != null) {
        val chosenGame = selectedGameType!!
        AlertDialog(
            onDismissRequest = { showDifficultyDialog = false },
            title = {
                Column {
                    Text(
                        text = if (isArabic) "اختر مستوى الصعوبة" else "Select Difficulty",
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isArabic) {
                            "${chosenGame.titleAr} • ${uiState.selectedAgeGroup.displayNameAr}"
                        } else {
                            "${chosenGame.titleEn} • ${uiState.selectedAgeGroup.displayNameEn}"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GameDifficulty.entries.forEach { diff ->
                        OutlinedButton(
                            onClick = {
                                onSelectDifficulty(diff)
                                onClearLastSubmission()
                                showDifficultyDialog = false
                                selectedGameType = null
                                onLaunchGame(chosenGame, diff, uiState.selectedAgeGroup)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("difficulty_btn_${diff.name}"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (isArabic) {
                                    "${diff.displayNameAr} (مكافأة ×${diff.xpMultiplier})"
                                } else {
                                    "${diff.displayNameEn} (XP ×${diff.xpMultiplier})"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isArabic) {
                            "يُحتسب التقدم والحد اليومي (${GameScoringEngine.DAILY_GAME_XP_CAP} XP) وفق الإجابات الصحيحة والدقة الفعلية."
                        } else {
                            "Scores and the ${GameScoringEngine.DAILY_GAME_XP_CAP} XP daily cap are computed from verified round accuracy."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDifficultyDialog = false }) {
                    Text(if (isArabic) "إلغاء" else "Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("games_hub_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("games_hub_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = if (isArabic) "رجوع" else "Back"
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isArabic) "ألعاب التفكير والتدريب الذهني" else "Brain Games & Mental Training",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isArabic) "تدريب معرفي حقيقي متكيّف مع العمر والمستوى" else "Real adaptive cognitive training offline & online",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item(key = "play_and_learn") {
            GardenEntry(isArabic, onOpenGarden)
        }

        // Age Group Selector
        item {
            Column {
                Text(
                    text = if (isArabic) "الفئة العمرية:" else "Age Group:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AgeGroup.entries.forEach { group ->
                        val selected = uiState.selectedAgeGroup == group
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAgeGroup(group) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("age_group_chip_${group.name}"),
                            label = {
                                Text(
                                    text = if (isArabic) {
                                        "${group.displayNameAr} (${group.ageRangeLabel})"
                                    } else {
                                        "${group.displayNameEn} (${group.ageRangeLabel})"
                                    },
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
            }
        }

        // Real Stats Dashboard Banner
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("games_stats_banner"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.tertiary
                                    )
                                )
                            )
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatHeaderMetric(
                                label = if (isArabic) "الجولات" else "Rounds",
                                value = "${uiState.completedGamesCount}",
                                tag = "stats_completed_count"
                            )
                            StatHeaderMetric(
                                label = if (isArabic) "نقاط اليوم" else "Today XP",
                                value = "+${uiState.totalXpEarnedToday}",
                                tag = "stats_today_xp"
                            )
                            StatHeaderMetric(
                                label = if (isArabic) "الدقة" else "Accuracy",
                                value = "${uiState.performanceProfile.averageAccuracyPercent}%",
                                tag = "stats_avg_accuracy"
                            )
                            StatHeaderMetric(
                                label = if (isArabic) "الاستمرار" else "Streak",
                                value = "${uiState.gameStreakDays}d",
                                tag = "stats_streak_days"
                            )
                        }
                    }

                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isArabic) "السقف اليومي لنقاط الألعاب" else "Daily Game XP Cap",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${uiState.totalXpEarnedToday} / ${GameScoringEngine.DAILY_GAME_XP_CAP} XP",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = {
                                (uiState.totalXpEarnedToday.toFloat() / GameScoringEngine.DAILY_GAME_XP_CAP.toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (uiState.isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = when {
                                            !uiState.isAuthenticated -> Icons.Default.Storage
                                            uiState.pendingSyncCount > 0 -> Icons.Default.CloudQueue
                                            else -> Icons.Default.CloudDone
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        !uiState.isAuthenticated -> if (isArabic) {
                                            "سجلات الألعاب محفوظة محليًا على الجهاز"
                                        } else {
                                            "Game records saved locally on device"
                                        }
                                        uiState.isSyncing -> if (isArabic) {
                                            "جارٍ مزامنة السجلات والتحقق من الخادم..."
                                        } else {
                                            "Syncing & verifying rounds with server..."
                                        }
                                        uiState.pendingSyncCount > 0 -> if (isArabic) {
                                            "${uiState.pendingSyncCount} جولة بانتظار المزامنة السحابية"
                                        } else {
                                            "${uiState.pendingSyncCount} round(s) queued for cloud sync"
                                        }
                                        uiState.lastSyncFailed -> if (isArabic) {
                                            "تعذّر الاتصال مؤقتًا — محفوظ محليًا لحين عودة الشبكة"
                                        } else {
                                            "Temporarily offline — safely stored until reconnect"
                                        }
                                        else -> if (isArabic) {
                                            "تمت مزامنة سجلات الألعاب مع حسابك"
                                        } else {
                                            "Game records synced with your account"
                                        }
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("games_sync_status_text")
                                )
                            }
                            if (uiState.isAuthenticated && !uiState.isSyncing) {
                                IconButton(
                                    onClick = onSyncNow,
                                    modifier = Modifier.testTag("games_sync_now_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Sync,
                                        contentDescription = if (isArabic) "مزامنة السجلات الآن" else "Sync game records now",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Adaptive Recommendation Card
        item {
            val rec = uiState.performanceProfile
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isArabic) "التوصية التكيفية التالية" else "Adaptive Next Challenge",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isArabic) rec.recommendationAr else rec.recommendationEn,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onSelectDifficulty(rec.recommendedDifficulty)
                            onClearLastSubmission()
                            onLaunchGame(rec.recommendedGame, rec.recommendedDifficulty, uiState.selectedAgeGroup)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("launch_recommended_game_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isArabic) {
                                "ابدأ: ${rec.recommendedGame.titleAr} (${rec.recommendedDifficulty.displayNameAr})"
                            } else {
                                "Start: ${rec.recommendedGame.titleEn} (${rec.recommendedDifficulty.displayNameEn})"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = if (isArabic) "الألعاب الذهنية المتوفرة (5)" else "Available Brain Games (5)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        items(games, key = { it.type.name }) { game ->
            val domainStats = uiState.statsByGame[game.type]
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .testTag("game_card_${game.type.name}")
                    .clickable {
                        selectedGameType = game.type
                        showDifficultyDialog = true
                    },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = game.icon,
                            contentDescription = if (isArabic) game.titleAr else game.titleEn,
                            tint = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isArabic) game.categoryAr else game.categoryEn,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                val badgeText = if (domainStats != null && domainStats.gamesPlayed > 0) {
                                    if (isArabic) "أفضل: ${domainStats.bestScore} • ${domainStats.gamesPlayed}×"
                                    else "Best: ${domainStats.bestScore} • ${domainStats.gamesPlayed}×"
                                } else {
                                    if (isArabic) "ابدأ الآن" else "New"
                                }
                                Text(
                                    text = badgeText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (isArabic) game.titleAr else game.titleEn,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isArabic) game.descAr else game.descEn,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Real Game History Section
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isArabic) "سجل الجولات المحفوظ" else "Saved Game History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (uiState.recentScores.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("games_empty_history_card"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isArabic) "لا توجد جولات مكتملة بعد" else "No completed rounds yet",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isArabic) "أكمل إحدى الألعاب الذهنية لتظهر نتيجتك ونقاطك هنا." else "Complete a brain game to see your score and XP here.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(uiState.recentScores.take(8), key = { it.sessionId.ifBlank { "${it.gameType}_${it.timestamp}" } }) { rec ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isArabic) rec.gameType.titleAr else rec.gameType.titleEn,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = if (isArabic) {
                                    "${rec.difficulty.displayNameAr} • دقة ${rec.accuracyPercent}% • ${rec.correctCount}/${rec.totalCount}"
                                } else {
                                    "${rec.difficulty.displayNameEn} • ${rec.accuracyPercent}% acc • ${rec.correctCount}/${rec.totalCount}"
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (rec.gameType == GameType.MEMORY_MATRIX) {
                                val status = when {
                                    rec.syncStatus == GameSyncStatus.QUEUED_FOR_SYNC ||
                                        rec.syncStatus == GameSyncStatus.QUEUED_PENDING_INSERT ->
                                        if (isArabic) "بانتظار المزامنة" else "Pending sync"
                                    rec.recordType == "TRAINING" -> if (isArabic) "تدريب" else "Practice"
                                    rec.isVerified -> if (isArabic) "إنجاز معتمد" else "Verified achievement"
                                    else -> if (isArabic) "على الجهاز" else "On device"
                                }
                                Text(status, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${rec.score} pts",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "+${rec.xpEarned} XP",
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = Color(0xFF10B981)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun StatHeaderMetric(label: String, value: String, tag: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = Color.White,
            modifier = Modifier.testTag(tag)
        )
    }
}
