package com.rtiqa.mobile.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Language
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

data class WordChallenge(
    val word: String,
    val scrambled: String,
    val hintAr: String,
    val hintEn: String,
    val options: List<String>
)

@Composable
fun WordGameScreen(
    difficulty: GameDifficulty,
    isArabic: Boolean,
    onBack: () -> Unit,
    onGameCompleted: (score: Int, xpEarned: Int) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val challenges = remember(difficulty) {
        when (difficulty) {
            GameDifficulty.EASY -> listOf(
                WordChallenge("ALGORITHM", "MROTIHLGA", "خطوات متسلسلة لحل مشكلة", "Step-by-step problem solving instructions", listOf("ALGORITHM", "DATABASE", "NETWORK", "PYTHON")),
                WordChallenge("SYNTAX", "XNTASY", "قواعد كتابة البرمجة", "Grammar rules of a programming language", listOf("SYNTAX", "SERVER", "CLIENT", "ROUTER"))
            )
            GameDifficulty.MEDIUM -> listOf(
                WordChallenge("ENCRYPTION", "NOCIPYRTNE", "تأمين وتحويل البيانات برمجيًا", "Secure data conversion", listOf("ENCRYPTION", "ALGORITHM", "FRAMEWORK", "STRUCTURE")),
                WordChallenge("POLYMORPHISM", "SMYHPYMLOROP", "تعدد الأشكال في البرمجة الكائنية", "Object-oriented polymorphism", listOf("POLYMORPHISM", "INHERITANCE", "ENCAPSULATION", "ABSTRACTION"))
            )
            GameDifficulty.HARD, GameDifficulty.EXPERT -> listOf(
                WordChallenge("ASYNCHRONOUS", "SNUOYRSCHONYA", "العمليات المتزامنة وغير المنتظرة", "Non-blocking concurrent execution", listOf("ASYNCHRONOUS", "CONCURRENCY", "PARALLELISM", "DISTRIBUTED")),
                WordChallenge("MICROSERVICES", "SERVICESMICRO", "هندسة الخدمات المصغرة", "Decoupled microservice architecture", listOf("MICROSERVICES", "MONOLITHIC", "CONTAINERIZATION", "ORCHESTRATION"))
            )
        }
    }

    var currentIndex by remember { mutableStateOf(0) }
    var score by remember { mutableStateOf(0) }
    var timeLeft by remember { mutableStateOf(30) }
    var isGameOver by remember { mutableStateOf(false) }
    var selectedOption by remember { mutableStateOf<String?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val current = challenges.getOrNull(currentIndex)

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
                    text = if (isArabic) "لعبة الكلمات والمصطلحات البرمجية 🔤" else "Vocab & Code Words 🔤",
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
                val xpEarned = (score * difficulty.xpMultiplier).toInt().coerceAtLeast(50)
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = "🎉", fontSize = 48.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (isArabic) "انتهت الجولة بنجاح!" else "Round Completed!",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "${if (isArabic) "النقاط:" else "Score:"} $score", fontSize = 18.sp)
                        Text(text = "${if (isArabic) "نقاط الخبرة XP:" else "XP Earned:"} +$xpEarned", fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = { onGameCompleted(score, xpEarned) },
                            modifier = Modifier.fillMaxWidth().testTag("finish_word_game_btn")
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
                        Text(text = "${if (isArabic) "السؤال" else "Question"} ${currentIndex + 1}/${challenges.size}", fontWeight = FontWeight.Bold)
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
                                text = if (isArabic) current.hintAr else current.hintEn,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = current.scrambled,
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                letterSpacing = 4.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    current.options.forEach { option ->
                        val isSelected = selectedOption == option
                        Button(
                            onClick = {
                                selectedOption = option
                                val correct = option == current.word
                                if (correct) {
                                    score += 20
                                    feedbackMessage = if (isArabic) "إجابة صحيحة! +20" else "Correct! +20"
                                } else {
                                    feedbackMessage = if (isArabic) "خطأ! الإجابة الصحيحة هي ${current.word}" else "Incorrect! Correct: ${current.word}"
                                }
                                coroutineScope.launch {
                                    delay(1200L)
                                    selectedOption = null
                                    feedbackMessage = null
                                    if (currentIndex + 1 < challenges.size) {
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
                            Text(text = option, fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
