package com.rtiqa.mobile.ui.games

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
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
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    var retry by remember(round.sessionId) { mutableIntStateOf(0) }
    var waitingTooLong by remember(round.sessionId, retry) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val submit by rememberUpdatedState(onSubmitRound)
    val latestResult = submissionResult?.takeIf { it.record.sessionId == round.sessionId }
    val requestExit: () -> Unit = { if (round.finished && latestResult != null) onBack() else confirmExit = true }
    BackHandler { requestExit() }

    // Only count time when the game is foregrounded; no orphaned mismatch jobs or background peeking.
    LaunchedEffect(lifecycle, round.sessionId, round.finished, confirmExit) {
        if (!round.finished && !confirmExit) {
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

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = requestExit, modifier = Modifier.testTag("game_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isArabic) "رجوع" else "Back")
            }
            Text(if (isArabic) "ذاكرة المفاهيم والتركيز" else "Memory & Focus Matrix",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text(
            if (isArabic) "${difficulty.displayNameAr} • ${ageGroup.displayNameAr} (${ageGroup.ageRangeLabel})"
            else "${difficulty.displayNameEn} • ${ageGroup.displayNameEn} (${ageGroup.ageRangeLabel})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))

        if (round.finished) {
            Text(
                if (isArabic) "الأزواج: ${round.correct}/${round.pairCount} • المحاولات: ${round.attempts.size} • الأخطاء: ${round.mistakes}"
                else "Pairs: ${round.correct}/${round.pairCount} • Attempts: ${round.attempts.size} • Mistakes: ${round.mistakes}",
                modifier = Modifier.testTag("memory_round_summary"), textAlign = TextAlign.Center
            )
            if (!round.completed) Text(
                if (isArabic) "انتهت حدود الجولة. حُفظت النتيجة كتدريب."
                else "Round limit reached. The result is recorded as practice.",
                style = MaterialTheme.typography.bodySmall
            )
            if (latestResult == null && waitingTooLong) {
                Text(if (isArabic) "تعذر تأكيد الحفظ حتى الآن." else "Saving has not been confirmed yet.")
                TextButton(onClick = { retry++ }) {
                    Text(if (isArabic) "إعادة محاولة الحفظ" else "Retry saving")
                }
            }
            GameVerifiedResultCard(
                submissionResult = latestResult,
                isArabic = isArabic,
                gameType = GameType.MEMORY_MATRIX,
                onPlayAgain = { round = MemoryRoundState.create(difficulty, ageGroup) },
                onReturnToHub = onBack
            )
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (round.previewMs > 0) {
                        val seconds = (round.previewMs + 999) / 1000
                        if (isArabic) "الحفظ: ${seconds} ث" else "Preview: ${seconds}s"
                    } else if (isArabic) "الزمن: ${round.elapsedMs / 1000} ث" else "Time: ${round.elapsedMs / 1000}s",
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold
                )
                Text(
                    if (isArabic) "الأزواج ${round.correct}/${round.pairCount}"
                    else "Pairs ${round.correct}/${round.pairCount}",
                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("memory_pairs")
                )
            }
            if (round.previewMs > 0) {
                Text(
                    if (isArabic) "احفظ مواقع البطاقات، ثم طابق كل مفهوم مع بطاقته الأخرى."
                    else "Memorize the card positions, then match each concept with its other card.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { round = round.start() }) {
                    Text(if (isArabic) "ابدأ الآن" else "Start Now")
                }
            } else {
                Text(
                    if (isArabic) "المحاولات: ${round.attempts.size} • الأخطاء: ${round.mistakes} • التتابع: ${round.streak}"
                    else "Attempts: ${round.attempts.size} • Mistakes: ${round.mistakes} • Streak: ${round.streak}",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth()
                )
            }
            LinearProgressIndicator(progress = { round.correct.toFloat() / round.pairCount },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)))
            round.latestConcept?.let { concept ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(if (isArabic) concept.factAr else concept.factEn,
                        modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val normalColumns = LogicAndMemoryBank.memoryGridColumns(difficulty)
                val columns = if (fontScale > 1.3f || maxWidth < 280.dp) minOf(2, normalColumns)
                    else if (maxWidth < 320.dp || fontScale > 1.15f) minOf(3, normalColumns) else normalColumns
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().testTag("memory_grid"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(round.deck, key = { index, _ -> index }) { index, concept ->
                        val visible = round.faceVisible(index)
                        val matched = index in round.matched
                        val label = if (isArabic) concept.labelAr else concept.labelEn
                        val description = if (visible) {
                            if (matched) (if (isArabic) "تمت المطابقة: " else "Matched: ") + label else label
                        } else if (isArabic) "بطاقة مخفية ${index + 1}" else "Hidden card ${index + 1}"
                        Card(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .semantics { contentDescription = description }
                                .testTag("memory_card_$index")
                                .clickable(enabled = round.canTap(index), role = Role.Button) {
                                    round = round.tap(index)
                                },
                            colors = CardDefaults.cardColors(containerColor = when {
                                matched -> MaterialTheme.colorScheme.secondaryContainer
                                round.mismatchMs > 0 && (index == round.first || index == round.second) ->
                                    MaterialTheme.colorScheme.errorContainer
                                visible -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            })
                        ) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (visible) {
                                    Text(if (matched) "✓ ${concept.symbol}" else concept.symbol,
                                        style = MaterialTheme.typography.titleLarge)
                                    Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold)
                                } else Text("✦", style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary)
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
