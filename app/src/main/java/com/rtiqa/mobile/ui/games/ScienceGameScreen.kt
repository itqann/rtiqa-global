package com.rtiqa.mobile.ui.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun ScienceGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit
) {
    val totalTime = when (difficulty) {
        GameDifficulty.EASY, GameDifficulty.MEDIUM -> 60
        GameDifficulty.HARD, GameDifficulty.EXPERT -> 75
    }

    var roundKey by remember { mutableIntStateOf(0) }
    var sessionId by remember(roundKey) { mutableStateOf(UUID.randomUUID().toString()) }
    val questions = remember(difficulty, ageGroup, roundKey) {
        WordAndScienceBank.getScienceRound(difficulty, ageGroup)
    }

    var currentIndex by remember(roundKey) { mutableIntStateOf(0) }
    var correctCount by remember(roundKey) { mutableIntStateOf(0) }
    var mistakesCount by remember(roundKey) { mutableIntStateOf(0) }
    var currentStreak by remember(roundKey) { mutableIntStateOf(0) }
    var comboPeak by remember(roundKey) { mutableIntStateOf(0) }
    var timeLeft by remember(roundKey) { mutableIntStateOf(totalTime) }
    var activeSeconds by remember(roundKey) { mutableIntStateOf(0) }
    var isGameOver by remember(roundKey) { mutableStateOf(false) }
    var selectedIndex by remember(roundKey) { mutableStateOf<Int?>(null) }
    var showExplanation by remember(roundKey) { mutableStateOf(false) }
    var submittedSessionId by remember(roundKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(roundKey, isGameOver, showExplanation) {
        while (!isGameOver && !showExplanation && timeLeft > 0) {
            delay(1000L)
            timeLeft -= 1
            activeSeconds += 1
            if (timeLeft <= 0) {
                isGameOver = true
            }
        }
    }

    LaunchedEffect(isGameOver, sessionId) {
        if (isGameOver && submittedSessionId != sessionId) {
            submittedSessionId = sessionId
            onSubmitRound(
                GameRoundSubmission(
                    sessionId = sessionId,
                    gameType = GameType.SCIENCE_TRIVIA,
                    difficulty = difficulty,
                    ageGroup = ageGroup,
                    correctCount = correctCount,
                    totalCount = questions.size,
                    mistakesCount = mistakesCount,
                    durationSeconds = activeSeconds.coerceAtLeast(1),
                    comboPeak = comboPeak,
                    isCompletedNormally = true
                )
            )
        }
    }

    val current = questions.getOrNull(currentIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GamePlayTopBar(
            title = if (isArabic) "مختبر العلوم والمعرفة" else "Science & Knowledge Lab",
            difficulty = difficulty,
            ageGroup = ageGroup,
            isArabic = isArabic,
            streak = currentStreak,
            timerText = "${timeLeft}s",
            isWarningTime = timeLeft <= 10,
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (isGameOver || current == null) {
            GameVerifiedResultCard(
                submissionResult = submissionResult?.takeIf { it.record.sessionId == sessionId },
                isArabic = isArabic,
                gameType = GameType.SCIENCE_TRIVIA,
                onPlayAgain = { roundKey++ },
                onReturnToHub = onBack
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isArabic) "السؤال ${currentIndex + 1} من ${questions.size}" else "Question ${currentIndex + 1} of ${questions.size}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (isArabic) current.disciplineAr else current.disciplineEn,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { (currentIndex + 1).toFloat() / questions.size },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                )

                Spacer(modifier = Modifier.height(18.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = if (isArabic) current.promptAr else current.promptEn,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 24.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                val options = if (isArabic) current.optionsAr else current.optionsEn
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    options.forEachIndexed { index, option ->
                        val isSelected = selectedIndex == index
                        val isCorrect = index == current.correctIndex
                        val btnColor = when {
                            selectedIndex == null -> MaterialTheme.colorScheme.surfaceVariant
                            isCorrect -> Color(0xFF10B981)
                            isSelected -> Color(0xFFEF4444)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }

                        Button(
                            onClick = {
                                if (selectedIndex == null) {
                                    selectedIndex = index
                                    if (isCorrect) {
                                        correctCount += 1
                                        currentStreak += 1
                                        if (currentStreak > comboPeak) comboPeak = currentStreak
                                    } else {
                                        mistakesCount += 1
                                        currentStreak = 0
                                    }
                                    showExplanation = true
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("science_option_$index"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = btnColor)
                        ) {
                            Text(
                                text = option,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selectedIndex != null && (isCorrect || isSelected)) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (showExplanation) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            val correctLabel = options.getOrNull(current.correctIndex).orEmpty()
                            Text(
                                text = if (selectedIndex == current.correctIndex) {
                                    if (isArabic) "✓ معلومة علمية دقيقة!" else "✓ Accurate Science Answer!"
                                } else {
                                    if (isArabic) "✗ الإجابة الصحيحة: $correctLabel" else "✗ Correct Answer: $correctLabel"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = if (selectedIndex == current.correctIndex) Color(0xFF10B981) else Color(0xFFEF4444)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (isArabic) current.explanationAr else current.explanationEn,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    selectedIndex = null
                                    showExplanation = false
                                    if (currentIndex < questions.lastIndex) {
                                        currentIndex += 1
                                    } else {
                                        isGameOver = true
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("science_next_btn"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (currentIndex < questions.lastIndex) {
                                        if (isArabic) "السؤال التالي ➔" else "Next Question ➔"
                                    } else {
                                        if (isArabic) "عرض النتيجة" else "Finish Round"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
