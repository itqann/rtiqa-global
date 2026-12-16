package com.rtiqa.mobile.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class GameItem(
    val type: GameType,
    val titleAr: String,
    val titleEn: String,
    val descAr: String,
    val descEn: String,
    val icon: ImageVector,
    val category: String
)

@Composable
fun GamesHubScreen(
    viewModel: GamesViewModel,
    isArabic: Boolean,
    onBack: () -> Unit,
    onLaunchGame: (GameType, GameDifficulty) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedGameType by remember { mutableStateOf<GameType?>(null) }
    var showDifficultyDialog by remember { mutableStateOf(false) }

    val games = listOf(
        GameItem(
            type = GameType.MATH_SPEED,
            titleAr = "سرعة الرياضيات والحساب 🧮",
            titleEn = "Math Speed & Arithmetic 🧮",
            descAr = "تحدي العمليات الحسابية السريعة والتركيز الحسابي بجميع المستويات.",
            descEn = "Fast-paced arithmetic calculations and number agility.",
            icon = Icons.Default.Calculate,
            category = if (isArabic) "رياضيات وتفكير رقمي" else "Math & Numbers"
        ),
        GameItem(
            type = GameType.MEMORY_MATRIX,
            titleAr = "ذاكرة البطاقات والتركيز 🧠",
            titleEn = "Memory Matrix & Focus 🧠",
            descAr = "اختبر قوة ذاكرتك البصرية ومطابقة الرموز التعليمية بدقة عالية.",
            descEn = "Test visual memory and educational symbol matching.",
            icon = Icons.Default.Psychology,
            category = if (isArabic) "ذاكرة وتركيز" else "Memory & Focus"
        ),
        GameItem(
            type = GameType.LOGIC_PUZZLE,
            titleAr = "التسلسل المنطقي والألغاز 💡",
            titleEn = "Logic Puzzles & Sequences 💡",
            descAr = "حل الألغاز الرياضية والاستدلالية والأنماط لتنمية مهارات التفكير.",
            descEn = "Solve reasoning puzzles and number sequence challenges.",
            icon = Icons.Default.Extension,
            category = if (isArabic) "منطق واستدلال" else "Logic & Reasoning"
        ),
        GameItem(
            type = GameType.WORD_VOCAB,
            titleAr = "لعبة الكلمات والمصطلحات 🔤",
            titleEn = "Vocab & Code Words 🔤",
            descAr = "فك شفرة الكلمات البرمجية والمصطلحات العلمية واللغوية بدقة.",
            descEn = "Unscramble programming and scientific vocabulary words.",
            icon = Icons.Default.Language,
            category = if (isArabic) "لغات ومصطلحات" else "Languages & Vocab"
        ),
        GameItem(
            type = GameType.SCIENCE_TRIVIA,
            titleAr = "مسابقة العلوم والمعرفة 🔬",
            titleEn = "Science & Knowledge Trivia 🔬",
            descAr = "اختبر معلوماتك العامة والعلمية في الفلك والفيزياء والكيمياء.",
            descEn = "Test your general and scientific knowledge across disciplines.",
            icon = Icons.Default.Science,
            category = if (isArabic) "علوم ومعرفة" else "Science & Knowledge"
        )
    )

    if (showDifficultyDialog && selectedGameType != null) {
        AlertDialog(
            onDismissRequest = { showDifficultyDialog = false },
            title = {
                Text(text = if (isArabic) "اختر مستوى الصعوبة" else "Select Difficulty", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GameDifficulty.values().forEach { diff ->
                        OutlinedButton(
                            onClick = {
                                viewModel.setDifficulty(diff)
                                showDifficultyDialog = false
                                val type = selectedGameType!!
                                selectedGameType = null
                                onLaunchGame(type, diff)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (isArabic) "${diff.displayNameAr} (مضاعف XP ×${diff.xpMultiplier})" else "${diff.displayNameEn} (XP ×${diff.xpMultiplier})",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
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
            .padding(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isArabic) "مركز الألعاب التعليمية والذهنية 🎮" else "Brain Games & Challenges Hub 🎮",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Daily Games Stats Banner
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = if (isArabic) "ألعاب مكتملة" else "Completed", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text = "${uiState.completedGamesCount}", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = if (isArabic) "نقاط الألعاب XP" else "Games XP", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text = "+${uiState.totalXpEarnedToday}", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = if (isArabic) "اختر لعبة للبدء 🎯" else "Choose a Game to Play 🎯",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))
        }

        items(games) { game ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable {
                        selectedGameType = game.type
                        showDifficultyDialog = true
                    },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = game.icon, contentDescription = game.titleAr, tint = Color.White)
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) game.category else game.category,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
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
    }
}
