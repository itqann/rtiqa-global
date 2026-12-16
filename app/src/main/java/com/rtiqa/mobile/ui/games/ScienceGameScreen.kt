package com.rtiqa.mobile.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ScienceQuestion(
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val correctIndex: Int
)

@Composable
fun ScienceGameScreen(
    difficulty: GameDifficulty,
    isArabic: Boolean,
    onBack: () -> Unit,
    onGameCompleted: (score: Int, xpEarned: Int) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val questions = remember(difficulty) {
        listOf(
            ScienceQuestion(
                promptAr = "ما هو العنصر الكيميائي الأكثر وفراً في قشرة الأرض؟",
                promptEn = "What is the most abundant chemical element in Earth's crust?",
                optionsAr = listOf("الأكسجين", "السيليكون", "الحديد", "الألومنيوم"),
                optionsEn = listOf("Oxygen", "Silicon", "Iron", "Aluminum"),
                correctIndex = 0
            ),
            ScienceQuestion(
                promptAr = "ما هي سرعة الضوء في الفراغ تقريباً؟",
                promptEn = "What is the approximate speed of light in vacuum?",
                optionsAr = listOf("300,000 كم/ثانية", "150,000 كم/ثانية", "1,000 كم/ثانية", "3,000,000 كم/ثانية"),
                optionsEn = listOf("300,000 km/s", "150,000 km/s", "1,000 km/s", "3,000,000 km/s"),
                correctIndex = 0
            ),
            ScienceQuestion(
                promptAr = "أي كوكب يُعرف بالكوكب الأحمر؟",
                promptEn = "Which planet is known as the Red Planet?",
                optionsAr = listOf("المريخ", "المشتري", "زحل", "الزهرة"),
                optionsEn = listOf("Mars", "Jupiter", "Saturn", "Venus"),
                correctIndex = 0
            )
        )
    }

    var currentIndex by remember { mutableStateOf(0) }
    var score by remember { mutableStateOf(0) }
    var timeLeft by remember { mutableStateOf(25) }
    var isGameOver by remember { mutableStateOf(false) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val current = questions.getOrNull(currentIndex)

    LaunchedEffect(isGameOver, timeLeft, currentIndex) {
        if (!isGameOver && timeLeft > 0) {
            delay(1000L)
            timeLeft--
        } else if (timeLeft == 0 && !isGameOver) {
            isGameOver = true
        }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isArabic) "مسابقة العلوم والمعرفة 🔬" else "Science & Knowledge Trivia 🔬",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isGameOver || current == null) {
                val xpEarned = (score * difficulty.xpMultiplier).toInt().coerceAtLeast(60)
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = "🧪", fontSize = 48.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (isArabic) "أتممت مسابقة العلوم بنجاح!" else "Science Challenge Completed!",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "${if (isArabic) "النقاط:" else "Score:"} $score", fontSize = 18.sp)
                        Text(text = "${if (isArabic) "نقاط الخبرة XP:" else "XP Earned:"} +$xpEarned", fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = { onGameCompleted(score, xpEarned) },
                            modifier = Modifier.fillMaxWidth().testTag("finish_science_game_btn")
                        ) {
                            Text(if (isArabic) "حفظ النتيجة والمتابعة" else "Save & Continue")
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "${if (isArabic) "السؤال" else "Question"} ${currentIndex + 1}/${questions.size}", fontWeight = FontWeight.Bold)
                        Text(text = "⏳ ${timeLeft}s", fontWeight = FontWeight.Bold, color = if (timeLeft < 10) Color.Red else MaterialTheme.colorScheme.primary)
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isArabic) current.promptAr else current.promptEn,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    val options = if (isArabic) current.optionsAr else current.optionsEn
                    options.forEachIndexed { index, option ->
                        val isSelected = selectedIndex == index
                        Button(
                            onClick = {
                                selectedIndex = index
                                val correct = index == current.correctIndex
                                if (correct) {
                                    score += 25
                                    feedbackMessage = if (isArabic) "إجابة علمية صحيحة! +25" else "Correct Science Answer! +25"
                                } else {
                                    feedbackMessage = if (isArabic) "إجابة غير دقيقة." else "Incorrect answer."
                                }
                                coroutineScope.launch {
                                    delay(1200L)
                                    selectedIndex = null
                                    feedbackMessage = null
                                    if (currentIndex + 1 < questions.size) {
                                        currentIndex++
                                    } else {
                                        isGameOver = true
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text(text = option, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    feedbackMessage?.let { msg ->
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(text = msg, fontWeight = FontWeight.Bold, color = if (msg.contains("صحيحة") || msg.contains("Correct")) Color(0xFF10B981) else Color.Red)
                    }
                }
            }
        }
    }
}
