package com.rtiqa.mobile.ui.games

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@Composable
fun MemoryGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit,
    ownerKey: String? = null
) {
    val saver = remember(ownerKey) {
        listSaver<MemoryRoundState, String>(
            save = { listOf(ownerKey.orEmpty()) + it.snapshot() },
            restore = { if (it.firstOrNull() == ownerKey.orEmpty()) MemoryRoundState.restore(it.drop(1)) else null }
        )
    }
    var round by rememberSaveable(difficulty, ageGroup, ownerKey, stateSaver = saver) {
        mutableStateOf(MemoryRoundState.create(difficulty, ageGroup))
    }
    var confirmExit by rememberSaveable(ownerKey) { mutableStateOf(false) }
    var retry by remember(round.sessionId) { mutableIntStateOf(0) }
    var waitingTooLong by remember(round.sessionId, retry) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val submit by rememberUpdatedState(onSubmitRound)
    val latestResult = submissionResult?.takeIf { it.record.sessionId == round.sessionId }
    val requestExit: () -> Unit = { if (round.finished && latestResult != null) onBack() else confirmExit = true }
    BackHandler { requestExit() }

    // Only count time when the game is foregrounded; no orphaned mismatch jobs or background peeking.
    val clockPaused = round.previewPending || (round.untimedPreview && round.previewMs > 0)
    LaunchedEffect(lifecycle, round.sessionId, round.finished, confirmExit, clockPaused) {
        if (!round.finished && !confirmExit && !clockPaused) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var previous = SystemClock.elapsedRealtime()
                while (!round.finished) {
                    delay(100)
                    val now = SystemClock.elapsedRealtime()
                    round = round.advance(now - previous)
                    previous = now
                }
            }
        }
    }
    // A restored round may be submitted again; the existing session ID is the idempotency key.
    LaunchedEffect(round.sessionId, round.finished, retry, latestResult != null) {
        if (round.finished && latestResult == null) {
            submit(round.submission(ownerKey))
            delay(8000)
            waitingTooLong = true
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = requestExit, modifier = Modifier.testTag("game_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isArabic) "رجوع" else "Back")
            }
            Text(if (isArabic) "ذاكرة المفاهيم والتركيز" else "Memory & Focus Matrix",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        if (round.finished) {
            val details = if (isArabic) {
                "محاولاتك على الجهاز: ${round.attempts.size} • الأخطاء: ${round.mistakes} • الأزواج: ${round.correct}/${round.pairCount}"
            } else {
                "Your attempts on this device: ${round.attempts.size} • Mistakes: ${round.mistakes} • Pairs: ${round.correct}/${round.pairCount}"
            }
            GameVerifiedResultCard(
                submissionResult = latestResult, isArabic = isArabic, gameType = GameType.MEMORY_MATRIX,
                onPlayAgain = { round = MemoryRoundState.create(difficulty, ageGroup) }, onReturnToHub = onBack,
                memoryDetails = details,
                onRetrySave = if (latestResult == null && waitingTooLong) ({ retry++ }) else null
            )
        } else {
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val normalColumns = LogicAndMemoryBank.memoryGridColumns(difficulty)
                val columns = if (fontScale > 1.3f || maxWidth < 280.dp) minOf(2, normalColumns)
                    else if (maxWidth < 320.dp || fontScale > 1.15f) minOf(3, normalColumns) else normalColumns
                val cardHeight = (100f * fontScale.coerceAtLeast(1f)).dp
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().testTag("memory_grid"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item(key = "memory_controls", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                if (isArabic) "${difficulty.displayNameAr} • ${ageGroup.displayNameAr} (${ageGroup.ageRangeLabel})"
                                else "${difficulty.displayNameEn} • ${ageGroup.displayNameEn} (${ageGroup.ageRangeLabel})",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (round.previewPending) {
                                Text(if (isArabic) "استعد أولًا. احفظ مواقع البطاقات ثم طابق المفاهيم."
                                    else "Get ready. Memorize the card positions, then match the concepts.")
                                Button(onClick = { round = round.beginPreview() },
                                    modifier = Modifier.fillMaxWidth().testTag("memory_begin_preview")) {
                                    Text(if (isArabic) "عرض البطاقات" else "Show cards")
                                }
                                OutlinedButton(onClick = { round = round.beginPreview(untimed = true) },
                                    modifier = Modifier.fillMaxWidth().testTag("memory_untimed_preview")) {
                                    Text(if (isArabic) "معاينة دون مؤقت (تدريب)" else "Untimed preview (practice)")
                                }
                                TextButton(onClick = { round = round.start() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                    Text(if (isArabic) "ابدأ الآن" else "Start Now")
                                }
                            } else if (round.previewMs > 0) {
                                Text(if (round.untimedPreview) {
                                    if (isArabic) "تدريب: خذ وقتك في حفظ جميع البطاقات." else "Practice: take your time to study every card."
                                } else {
                                    val seconds = (round.previewMs + 999) / 1000
                                    if (isArabic) "احفظ المواقع: ${seconds} ث" else "Memorize positions: ${seconds}s"
                                }, style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { round = round.start() }, modifier = Modifier.align(Alignment.CenterHorizontally)
                                    .testTag("memory_start_round")) {
                                    Text(if (isArabic) "ابدأ الآن" else "Start Now")
                                }
                            } else {
                                Text(
                                    if (isArabic) "الزمن: ${round.elapsedMs / 1000} ث • الأزواج: ${round.correct}/${round.pairCount}"
                                    else "Time: ${round.elapsedMs / 1000}s • Pairs: ${round.correct}/${round.pairCount}",
                                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("memory_pairs")
                                )
                                Text(
                                    if (isArabic) "المحاولات: ${round.attempts.size} • الأخطاء: ${round.mistakes} • التتابع: ${round.streak}"
                                    else "Attempts: ${round.attempts.size} • Mistakes: ${round.mistakes} • Streak: ${round.streak}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            LinearProgressIndicator(progress = { round.correct.toFloat() / round.pairCount },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp).clip(RoundedCornerShape(3.dp)))
                        }
                    }
                    itemsIndexed(round.deck, key = { index, _ -> index }) { index, concept ->
                        val visible = round.faceVisible(index)
                        val matched = index in round.matched
                        val label = if (isArabic) concept.labelAr else concept.labelEn
                        val description = if (visible) label else if (isArabic) "بطاقة مخفية ${index + 1}" else "Hidden card ${index + 1}"
                        val cardStatus = when {
                            matched -> if (isArabic) "تمت المطابقة" else "Matched"
                            visible -> if (isArabic) "مكشوفة" else "Revealed"
                            else -> if (isArabic) "مخفية" else "Hidden"
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth().height(cardHeight).clip(RoundedCornerShape(14.dp))
                                .testTag("memory_card_$index")
                                .clickable(enabled = round.canTap(index), role = Role.Button) { round = round.tap(index) }
                                .semantics { contentDescription = description; stateDescription = cardStatus },
                            colors = CardDefaults.cardColors(containerColor = when {
                                matched -> MaterialTheme.colorScheme.secondaryContainer
                                round.mismatchMs > 0 && (index == round.first || index == round.second) -> MaterialTheme.colorScheme.errorContainer
                                visible -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            })
                        ) {
                            Column(Modifier.fillMaxSize().padding(6.dp).clearAndSetSemantics {},
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                if (visible) {
                                    Text(if (matched) "✓ ${concept.symbol}" else concept.symbol, style = MaterialTheme.typography.titleLarge)
                                    Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                } else Text("✦", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    // The learning fact never moves the cards when a new pair is found.
                    round.latestConcept?.let { concept ->
                        item(key = "memory_fact", span = { GridItemSpan(maxLineSpan) }) {
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (isArabic) concept.factAr else concept.factEn,
                                    modifier = Modifier.padding(10.dp).testTag("memory_fact"),
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text(if (isArabic) "مغادرة الجولة؟" else "Leave round?") },
        text = { Text(if (isArabic) "لن تُحفظ الجولة غير المكتملة أو النتيجة التي لم يتأكد حفظها."
            else "An unfinished round or a result not confirmed saved may be lost.") },
        confirmButton = { TextButton(onClick = onBack) { Text(if (isArabic) "مغادرة" else "Leave") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(if (isArabic) "متابعة" else "Continue") } }
    )
}
