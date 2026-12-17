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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun WordGameScreen(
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
    val challenges = remember(difficulty, ageGroup, isArabic, roundKey) {
        WordAndScienceBank.getWordRound(difficulty, ageGroup, isArabic)
    }

    var currentIndex by remember(roundKey) { mutableIntStateOf(0) }
    var correctCount by remember(roundKey) { mutableIntStateOf(0) }
    var mistakesCount by remember(roundKey) { mutableIntStateOf(0) }
    var currentStreak by remember(roundKey) { mutableIntStateOf(0) }
    var comboPeak by remember(roundKey) { mutableIntStateOf(0) }
    var timeLeft by remember(roundKey) { mutableIntStateOf(totalTime) }
    var activeSeconds by remember(roundKey) { mutableIntStateOf(0) }
    var isGameOver by remember(roundKey) { mutableStateOf(false) }
    var selectedOption by remember(roundKey) { mutableStateOf<String?>(null) }
    var showDefinition by remember(roundKey) { mutableStateOf(false) }
    var submittedSessionId by remember(roundKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(roundKey, isGameOver, showDefinition) {
        while (!isGameOver && !showDefinition && timeLeft > 0) {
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
                    gameType = GameType.WORD_VOCAB,
                    difficulty = difficulty,
                    ageGroup = ageGroup,
                    correctCount = correctCount,
                    totalCount = challenges.size,
                    mistakesCount = mistakesCount,
                    durationSeconds = activeSeconds.coerceAtLeast(1),
                    comboPeak = comboPeak,
                    isCompletedNormally = true
                )
            )
        }
    }

    val current = challenges.getOrNull(currentIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GamePlayTopBar(
            title = if (isArabic) "تفكيك الكلمات والمصطلحات" else "STEM Vocab & Word Lab",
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
                gameType = GameType.WORD_VOCAB,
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
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isArabic) "المصطلح ${currentIndex + 1} من ${challenges.size}" else "Word ${currentIndex + 1} of ${challenges.size}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { (currentIndex + 1).toFloat() / challenges.size },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                )

                Spacer(modifier = Modifier.height(20.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isArabic) "التعريف الدلالي:" else "Meaning Hint:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = current.hint,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        // Display scrambled letters cleanly separated so Arabic ligatures remain readable as individual tiles.
                        val spacedLetters = current.scrambled
                            .replace(" ", "  /  ")
                            .toCharArray()
                            .joinToString(" · ")
                        Text(
                            text = spacedLetters,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    current.options.forEachIndexed { idx, option ->
                        val isSelected = selectedOption == option
                        val isCorrect = option == current.targetWord
                        val btnColor = when {
                            selectedOption == null -> MaterialTheme.colorScheme.surfaceVariant
                            isCorrect -> Color(0xFF10B981)
                            isSelected -> Color(0xFFEF4444)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Button(
                            onClick = {
                                if (selectedOption == null) {
                                    selectedOption = option
                                    if (isCorrect) {
                                        correctCount += 1
                                        currentStreak += 1
                                        if (currentStreak > comboPeak) comboPeak = currentStreak
                                    } else {
                                        mistakesCount += 1
                                        currentStreak = 0
                                    }
                                    showDefinition = true
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("word_option_$idx"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = btnColor)
                        ) {
                            Text(
                                text = option,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedOption != null && (isCorrect || isSelected)) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (showDefinition) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = if (selectedOption == current.targetWord) {
                                    if (isArabic) "✓ أحسنت! المصطلح هو: ${current.targetWord}" else "✓ Correct: ${current.targetWord}"
                                } else {
                                    if (isArabic) "✗ المصطلح الصحيح هو: ${current.targetWord}" else "✗ Correct Word: ${current.targetWord}"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = if (selectedOption == current.targetWord) Color(0xFF10B981) else Color(0xFFEF4444)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = current.definition, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    selectedOption = null
                                    showDefinition = false
                                    if (currentIndex < challenges.lastIndex) {
                                        currentIndex += 1
                                    } else {
                                        isGameOver = true
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("word_next_btn"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (currentIndex < challenges.lastIndex) {
                                        if (isArabic) "المصطلح التالي ➔" else "Next Word ➔"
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
