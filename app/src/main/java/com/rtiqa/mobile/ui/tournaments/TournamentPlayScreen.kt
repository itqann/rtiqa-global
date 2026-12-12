package com.rtiqa.mobile.ui.tournaments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentPlayScreen(
    viewModel: TournamentsViewModel,
    isArabic: Boolean,
    onBack: () -> Unit,
    onViewLeaderboard: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val tournament = uiState.activeTournament ?: return
    val questions = uiState.questions
    val currentIndex = uiState.currentQuestionIndex
    val currentQuestion = questions.getOrNull(currentIndex)

    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var timeRemainingSeconds by remember { mutableIntStateOf(tournament.durationMinutes * 60) }
    var showConfirmSubmitDialog by remember { mutableStateOf(false) }

    // Countdown Timer with Anti-Cheat auto-submission on expiration
    LaunchedEffect(Unit) {
        while (timeRemainingSeconds > 0 && uiState.submissionResult == null) {
            delay(1000L)
            elapsedSeconds++
            timeRemainingSeconds--
        }
        if (timeRemainingSeconds <= 0 && uiState.submissionResult == null) {
            viewModel.submitTournament(elapsedSeconds) { _, _, _ -> }
        }
    }

    // Confirmation Dialog
    if (showConfirmSubmitDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmSubmitDialog = false },
            title = {
                Text(
                    text = if (isArabic) "تسليم إجابات البطولة 🏁" else "Submit Tournament 🏁",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val answeredCount = uiState.selectedAnswers.size
                Text(
                    text = if (isArabic)
                        "لقد أجبت على $answeredCount من أصل ${questions.size} أسئلة. هل أنت متأكد من تسليم الإجابات واحتساب نتيجتك التنافسية؟"
                    else
                        "You answered $answeredCount of ${questions.size} questions. Are you sure you want to finalize your official submission?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmSubmitDialog = false
                        viewModel.submitTournament(elapsedSeconds) { _, _, _ -> }
                    },
                    modifier = Modifier.testTag("confirm_submit_button")
                ) {
                    Text(if (isArabic) "تأكيد التسليم" else "Confirm Submission")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmSubmitDialog = false }) {
                    Text(if (isArabic) "إلغاء" else "Cancel")
                }
            }
        )
    }

    // Result Dialog upon submission
    uiState.submissionResult?.let { result ->
        AlertDialog(
            onDismissRequest = {},
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "نتيجة البطولة الرسمية 🏆" else "Official Tournament Result 🏆",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isArabic) "النتيجة: ${result.score} / ${result.maxScore} نقطة"
                        else "Score: ${result.score} / ${result.maxScore} points",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = if (isArabic) "الترتيب التنافسي: المركز #${result.rank}"
                        else "Competitive Rank: Position #${result.rank}",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isArabic) "المكافآت التعليمية: +${result.xpEarned} XP و +${result.coinsEarned} Coins"
                        else "Educational Rewards: +${result.xpEarned} XP & +${result.coinsEarned} Coins",
                        color = Color(0xFF10B981)
                    )
                    if (result.isChildMasked) {
                        Text(
                            text = if (isArabic) "🛡️ تم حماية خصوصية الطفل على لوحة الصدارة العامة بموجب معايير COPPA."
                            else "🛡️ Child privacy protected with anonymous ranking pseudonym.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onViewLeaderboard,
                    modifier = Modifier.testTag("view_results_leaderboard_btn")
                ) {
                    Text(if (isArabic) "لوحة الشرف والشهادة 📜" else "Leaderboard & Certificate 📜")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = tournament.title(isArabic),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (timeRemainingSeconds < 120) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            val mins = timeRemainingSeconds / 60
                            val secs = timeRemainingSeconds % 60
                            Text(
                                text = String.format("%02d:%02d", mins, secs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (timeRemainingSeconds < 120) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("play_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isArabic) "رجوع" else "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            if (uiState.errorMessage != null) {
                Text(if (isArabic) "لم يتم تأكيد العملية من الخادم. حاول مجدداً." else "The server did not confirm the request. Please try again.", color = MaterialTheme.colorScheme.error)
            }
            // Progress Bar
            val progress = if (questions.isNotEmpty()) (currentIndex + 1).toFloat() / questions.size else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isArabic) "السؤال ${currentIndex + 1} من ${questions.size}" else "Question ${currentIndex + 1} of ${questions.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${currentQuestion?.points ?: 20} ${if (isArabic) "نقطة" else "pts"}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Question Prompt Card
            if (currentQuestion != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = currentQuestion.prompt(isArabic),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Options List
                val options = currentQuestion.options(isArabic)
                val selectedOption = uiState.selectedAnswers[currentQuestion.id]

                options.forEachIndexed { optIndex, optionText ->
                    val isSelected = selectedOption == optIndex
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .clickable {
                                viewModel.selectOption(currentQuestion.id, optIndex)
                            }
                            .testTag("option_${currentQuestion.id}_$optIndex"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    viewModel.selectOption(currentQuestion.id, optIndex)
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = optionText,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Navigation Buttons (Prev / Next / Submit)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.prevQuestion() },
                    enabled = currentIndex > 0,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("prev_question_button")
                ) {
                    Text(if (isArabic) "السابق" else "Previous")
                }

                if (currentIndex < questions.size - 1) {
                    Button(
                        onClick = { viewModel.nextQuestion() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("next_question_button")
                    ) {
                        Text(if (isArabic) "التالي" else "Next")
                    }
                } else {
                    Button(
                        onClick = { showConfirmSubmitDialog = true },
                        enabled = !uiState.isSubmitting && questions.isNotEmpty() && uiState.submissionResult == null,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("submit_tournament_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isArabic) "تسليم المنافسة" else "Submit")
                    }
                }
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}
