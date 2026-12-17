package com.rtiqa.mobile.ui.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

data class MemoryCard(
    val id: Int,
    val concept: MemoryConceptPair,
    val isFlipped: Boolean = false,
    val isMatched: Boolean = false
)

@Composable
fun MemoryGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit
) {
    val scope = rememberCoroutineScope()
    var roundKey by remember { mutableIntStateOf(0) }
    var sessionId by remember(roundKey) { mutableStateOf(UUID.randomUUID().toString()) }

    val pairs = remember(difficulty, ageGroup, roundKey) {
        LogicAndMemoryBank.getMemoryPairs(difficulty, ageGroup)
    }
    val columns = LogicAndMemoryBank.memoryGridColumns(difficulty)
    val previewSeconds = when (difficulty) {
        GameDifficulty.EASY -> 3
        GameDifficulty.MEDIUM -> 3
        GameDifficulty.HARD -> 4
        GameDifficulty.EXPERT -> 4
    }

    var cards by remember(roundKey, pairs) {
        mutableStateOf(
            (pairs + pairs)
                .shuffled()
                .mapIndexed { index, pair -> MemoryCard(id = index, concept = pair) }
        )
    }

    var isPreviewPhase by remember(roundKey) { mutableStateOf(true) }
    var previewRemaining by remember(roundKey) { mutableIntStateOf(previewSeconds) }
    var firstSelectedCardIndex by remember(roundKey) { mutableStateOf<Int?>(null) }
    var moves by remember(roundKey) { mutableIntStateOf(0) }
    var mistakes by remember(roundKey) { mutableIntStateOf(0) }
    var matchedPairs by remember(roundKey) { mutableIntStateOf(0) }
    var currentStreak by remember(roundKey) { mutableIntStateOf(0) }
    var comboPeak by remember(roundKey) { mutableIntStateOf(0) }
    var isChecking by remember(roundKey) { mutableStateOf(false) }
    var isWon by remember(roundKey) { mutableStateOf(false) }
    var elapsedSeconds by remember(roundKey) { mutableIntStateOf(0) }
    var latestFact by remember(roundKey) { mutableStateOf<String?>(null) }
    var submittedSessionId by remember(roundKey) { mutableStateOf<String?>(null) }

    // Brief preview peek countdown before hiding cards.
    LaunchedEffect(roundKey, isPreviewPhase) {
        while (isPreviewPhase && previewRemaining > 0) {
            delay(1000L)
            previewRemaining -= 1
            if (previewRemaining <= 0) {
                isPreviewPhase = false
            }
        }
    }

    // Active play timer after preview ends.
    LaunchedEffect(roundKey, isPreviewPhase, isWon) {
        while (!isPreviewPhase && !isWon) {
            delay(1000L)
            elapsedSeconds += 1
        }
    }

    LaunchedEffect(matchedPairs, pairs.size) {
        if (matchedPairs == pairs.size && pairs.isNotEmpty()) {
            isWon = true
        }
    }

    LaunchedEffect(isWon, sessionId) {
        if (isWon && submittedSessionId != sessionId) {
            submittedSessionId = sessionId
            onSubmitRound(
                GameRoundSubmission(
                    sessionId = sessionId,
                    gameType = GameType.MEMORY_MATRIX,
                    difficulty = difficulty,
                    ageGroup = ageGroup,
                    correctCount = matchedPairs,
                    totalCount = pairs.size,
                    mistakesCount = mistakes,
                    durationSeconds = elapsedSeconds.coerceAtLeast(1),
                    comboPeak = comboPeak,
                    isCompletedNormally = true
                )
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GamePlayTopBar(
            title = if (isArabic) "ذاكرة المفاهيم والتركيز" else "Memory & Focus Matrix",
            difficulty = difficulty,
            ageGroup = ageGroup,
            isArabic = isArabic,
            streak = currentStreak,
            timerText = if (isPreviewPhase) "👀 ${previewRemaining}s" else "${elapsedSeconds}s",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (isWon) {
            GameVerifiedResultCard(
                submissionResult = submissionResult?.takeIf { it.record.sessionId == sessionId },
                isArabic = isArabic,
                gameType = GameType.MEMORY_MATRIX,
                onPlayAgain = { roundKey++ },
                onReturnToHub = onBack
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPreviewPhase) {
                        if (isArabic) "احفظ مواقع المفاهيم خلال ${previewRemaining}ث..." else "Memorize card positions (${previewRemaining}s)..."
                    } else {
                        if (isArabic) "الأزواج: $matchedPairs/${pairs.size} • المحاولات: $moves"
                        else "Pairs: $matchedPairs/${pairs.size} • Moves: $moves"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isPreviewPhase) {
                    TextButton(onClick = { isPreviewPhase = false }) {
                        Text(if (isArabic) "ابدأ الآن" else "Start Now", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { matchedPairs.toFloat() / pairs.size.coerceAtLeast(1) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            AnimatedVisibility(visible = latestFact != null) {
                latestFact?.let { fact ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "💡 $fact",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(cards, key = { _, item -> item.id }) { index, card ->
                    val faceVisible = isPreviewPhase || card.isFlipped || card.isMatched
                    val cardLabel = if (isArabic) card.concept.labelAr else card.concept.labelEn
                    val cardDescription = if (faceVisible) cardLabel else (if (isArabic) "بطاقة مخفية" else "Hidden card")

                    Card(
                        modifier = Modifier
                            .aspectRatio(0.92f)
                            .clip(RoundedCornerShape(16.dp))
                            .semantics { contentDescription = cardDescription }
                            .testTag("memory_card_$index")
                            .clickable(
                                enabled = !isPreviewPhase && !card.isFlipped && !card.isMatched && !isChecking
                            ) {
                                cards = cards.toMutableList().also {
                                    it[index] = card.copy(isFlipped = true)
                                }
                                val firstIdx = firstSelectedCardIndex
                                if (firstIdx == null) {
                                    firstSelectedCardIndex = index
                                } else {
                                    moves += 1
                                    isChecking = true
                                    val firstCard = cards[firstIdx]
                                    if (firstCard.concept.pairId == card.concept.pairId) {
                                        cards = cards.toMutableList().also {
                                            it[firstIdx] = firstCard.copy(isFlipped = true, isMatched = true)
                                            it[index] = card.copy(isFlipped = true, isMatched = true)
                                        }
                                        matchedPairs += 1
                                        currentStreak += 1
                                        if (currentStreak > comboPeak) comboPeak = currentStreak
                                        latestFact = if (isArabic) card.concept.factAr else card.concept.factEn
                                        firstSelectedCardIndex = null
                                        isChecking = false
                                    } else {
                                        mistakes += 1
                                        currentStreak = 0
                                        scope.launch {
                                            delay(650L)
                                            cards = cards.toMutableList().also {
                                                it[firstIdx] = firstCard.copy(isFlipped = false)
                                                it[index] = card.copy(isFlipped = false)
                                            }
                                            firstSelectedCardIndex = null
                                            isChecking = false
                                        }
                                    }
                                }
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                card.isMatched -> Color(0xFF10B981).copy(alpha = 0.22f)
                                faceVisible -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (faceVisible) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = card.concept.symbol,
                                        fontSize = if (columns >= 4) 24.sp else 28.sp
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = cardLabel,
                                        fontSize = if (columns >= 4) 10.sp else 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 13.sp
                                    )
                                }
                            } else {
                                Text(
                                    text = "✦",
                                    fontSize = 26.sp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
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
