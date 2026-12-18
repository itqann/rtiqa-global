package com.rtiqa.mobile.ui.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
fun LogicGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit
) {
    var roundKey by remember { mutableIntStateOf(0) }
    var sessionId by remember(roundKey) { mutableStateOf(UUID.randomUUID().toString()) }
    val puzzles = remember(difficulty, ageGroup, roundKey) {
        LogicAndMemoryBank.getLogicRound(difficulty, ageGroup)
    }

    var currentIndex by remember(roundKey) { mutableIntStateOf(0) }
    var correctCount by remember(roundKey) { mutableIntStateOf(0) }
    var mistakesCount by remember(roundKey) { mutableIntStateOf(0) }
    var currentStreak by remember(roundKey) { mutableIntStateOf(0) }
    var comboPeak by remember(roundKey) { mutableIntStateOf(0) }
    var elapsedSeconds by remember(roundKey) { mutableIntStateOf(0) }
    var selectedOption by remember(roundKey) { mutableStateOf<Int?>(null) }
    var showHint by remember(roundKey) { mutableStateOf(false) }
    var showExplanation by remember(roundKey) { mutableStateOf(false) }
    var isFinished by remember(roundKey) { mutableStateOf(false) }
    var submittedSessionId by remember(roundKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(roundKey, isFinished, showExplanation) {
        while (!isFinished && !showExplanation) {
            delay(1000L)
            elapsedSeconds += 1
        }
    }

    LaunchedEffect(isFinished, sessionId) {
        if (isFinished && submittedSessionId != sessionId) {
            submittedSessionId = sessionId
            onSubmitRound(
                GameRoundSubmission(
                    sessionId = sessionId,
                    gameType = GameType.LOGIC_PUZZLE,
                    difficulty = difficulty,
                    ageGroup = ageGroup,
                    correctCount = correctCount,
                    totalCount = puzzles.size,
                    mistakesCount = mistakesCount,
                    durationSeconds = elapsedSeconds.coerceAtLeast(1),
                    comboPeak = comboPeak,
                    isCompletedNormally = true
                )
            )
        }
    }

    val currentPuzzle = puzzles.getOrNull(currentIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GamePlayTopBar(
            title = if (isArabic) "التسلسل المنطقي والألغاز" else "Logic Puzzles & Sequences",
            difficulty = difficulty,
            ageGroup = ageGroup,
            isArabic = isArabic,
            streak = currentStreak,
            timerText = "${elapsedSeconds}s",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (isFinished || currentPuzzle == null) {
            GameVerifiedResultCard(
                submissionResult = submissionResult?.takeIf { it.record.sessionId == sessionId },
                isArabic = isArabic,
                gameType = GameType.LOGIC_PUZZLE,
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
                        text = if (isArabic) "اللغز ${currentIndex + 1} من ${puzzles.size}" else "Puzzle ${currentIndex + 1} of ${puzzles.size}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (isArabic) currentPuzzle.categoryAr else currentPuzzle.categoryEn,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { (currentIndex + 1).toFloat() / puzzles.size },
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
                            text = if (isArabic) currentPuzzle.promptAr else currentPuzzle.promptEn,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 24.sp
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = { showHint = !showHint },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.TipsAndUpdates,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isArabic) "تلميح تعليمي" else "Show Hint",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        AnimatedVisibility(visible = showHint) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            ) {
                                Text(
                                    text = if (isArabic) currentPuzzle.hintAr else currentPuzzle.hintEn,
                                    modifier = Modifier.padding(12.dp),
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                val options = if (isArabic) currentPuzzle.optionsAr else currentPuzzle.optionsEn
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    options.forEachIndexed { index, option ->
                        val isSelected = selectedOption == index
                        val isCorrect = index == currentPuzzle.correctIndex
                        val btnColor = when {
                            selectedOption == null -> MaterialTheme.colorScheme.surfaceVariant
                            isCorrect -> Color(0xFF10B981)
                            isSelected -> Color(0xFFEF4444)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }

                        Button(
                            onClick = {
                                if (selectedOption == null) {
                                    selectedOption = index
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
                                .testTag("logic_option_$index"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = btnColor)
                        ) {
                            Text(
                                text = option,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selectedOption != null && (isCorrect || isSelected)) Color.White else MaterialTheme.colorScheme.onSurface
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Lightbulb,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isArabic) "التفسير المنطقي:" else "Logical Explanation:",
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFD97706),
                                    fontSize = 13.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (isArabic) currentPuzzle.explanationAr else currentPuzzle.explanationEn,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    selectedOption = null
                                    showHint = false
                                    showExplanation = false
                                    if (currentIndex < puzzles.lastIndex) {
                                        currentIndex += 1
                                    } else {
                                        isFinished = true
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("logic_next_btn"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (currentIndex < puzzles.lastIndex) {
                                        if (isArabic) "اللغز التالي ➔" else "Next Puzzle ➔"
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
