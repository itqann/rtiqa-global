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
import androidx.lifecycle.LifecycleEventObserver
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
    val saver = remember(difficulty, ageGroup, ownerKey) {
        listSaver<MemoryRoundState, String>(
            save = { listOf(ownerKey.orEmpty()) + it.snapshot() },
            restore = { saved ->
                if (saved.firstOrNull() != ownerKey.orEmpty()) null
                else MemoryRoundState.restore(saved.drop(1))?.takeIf {
                    it.difficulty == difficulty && it.ageGroup == ageGroup
                }
            }
        )
    }
    var round by rememberSaveable(difficulty, ageGroup, ownerKey, stateSaver = saver) {
        mutableStateOf(MemoryRoundState.create(difficulty, ageGroup))
    }
    val previewDurationMs = round.previewDurationMs
    var confirmExit by rememberSaveable(ownerKey) { mutableStateOf(false) }
    var retry by remember(round.sessionId) { mutableIntStateOf(0) }
    var waitingTooLong by remember(round.sessionId, retry) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var inBackground by remember(lifecycle) { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) inBackground = true
            if (event == Lifecycle.Event.ON_RESUME) inBackground = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val covered = confirmExit || inBackground
    val submit by rememberUpdatedState(onSubmitRound)
    val latestResult = submissionResult?.takeIf { it.record.sessionId == round.sessionId }
    val requestExit: () -> Unit = { if (round.finished && latestResult != null) onBack() else confirmExit = true }
    BackHandler { requestExit() }

    // Only count time when the game is foregrounded; no orphaned mismatch jobs or background peeking.
    val clockPaused = round.previewPending || (round.untimedPreview && round.previewMs > 0)
    LaunchedEffect(lifecycle, round.sessionId, round.finished, covered, clockPaused) {
        if (!round.finished && !covered && !clockPaused) {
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
            val details = when {
                round.completed -> null
                round.attempts.size >= MemoryRoundState.MAX_ATTEMPTS ->
                    if (isArabic) "انتهت الجولة بعد 100 محاولة. حُفظت الأزواج التي طابقتها للتدريب."
                    else "You reached 100 attempts. Your matches count as practice."
                else -> if (isArabic) "انتهى وقت الجولة. حُفظت الأزواج التي طابقتها للتدريب."
                    else "Time is up. Your matches count as practice."
            }
            GameVerifiedResultCard(
                submissionResult = latestResult, isArabic = isArabic, gameType = GameType.MEMORY_MATRIX,
                onPlayAgain = { round = MemoryRoundState.create(difficulty, ageGroup) }, onReturnToHub = onBack,
                memoryDetails = details,
                memoryReview = { MemoryConceptReview(round, isArabic) },
                onRetrySave = if (latestResult == null && waitingTooLong) ({ retry++ }) else null
            )
        } else {
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val normalColumns = LogicAndMemoryBank.memoryGridColumns(difficulty)
                val columns = if (fontScale > 1.3f || maxWidth < 280.dp) minOf(2, normalColumns)
                    else if (maxWidth < 320.dp || fontScale > 1.15f) minOf(3, normalColumns) else normalColumns
                val cardHeight = (104f * fontScale.coerceAtLeast(1f)).dp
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
                                val seconds = previewDurationMs / 1000
                                Text(if (isArabic) "احفظ مواقع البطاقات خلال $seconds ث، ثم طابق كل بطاقتين متشابهتين."
                                    else "Study the cards for $seconds seconds, then find each matching pair.")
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
                                    if (isArabic) "خذ وقتك في التدريب. يمكنك كسب حتى 5 نقاط خبرة دون عملات." else "Study at your own pace. Practice earns up to 5 XP and no coins."
                                } else {
                                    val seconds = (round.previewMs + 999) / 1000
                                    if (isArabic) "احفظ المواقع • ${seconds} ث" else "Memorize positions • ${seconds}s"
                                }, style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { round = round.start() }, modifier = Modifier.align(Alignment.CenterHorizontally)
                                    .testTag("memory_start_round")) {
                                    Text(if (isArabic) "ابدأ الآن" else "Start Now")
                                }
                            } else {
                                Text(
                                    if (isArabic) "الزمن ${round.elapsedMs / 1000} ث • الأزواج ${round.correct} من ${round.pairCount}"
                                    else "Time: ${round.elapsedMs / 1000}s • Pairs: ${round.correct}/${round.pairCount}",
                                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("memory_pairs")
                                )
                                Text(
                                    if (isArabic) "المحاولات ${round.attempts.size} • الأخطاء ${round.mistakes} • التتابع ${round.streak}"
                                    else "Attempts: ${round.attempts.size} • Mistakes: ${round.mistakes} • Streak: ${round.streak}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            LinearProgressIndicator(progress = {
                                if (!round.previewPending && !round.untimedPreview && round.previewMs > 0)
                                    round.previewMs.toFloat() / previewDurationMs
                                else round.correct.toFloat() / round.pairCount
                            },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp).clip(RoundedCornerShape(3.dp)))
                        }
                    }
                    itemsIndexed(round.deck, key = { index, _ -> index }) { index, concept ->
                        val visible = !covered && round.faceVisible(index)
                        val matched = !covered && index in round.matched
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
                                .clickable(enabled = !covered && round.canTap(index), role = Role.Button) {
                                    if (!covered) round = round.tap(index)
                                }
                                .semantics { contentDescription = description; stateDescription = cardStatus },
                            colors = CardDefaults.cardColors(containerColor = when {
                                matched -> MaterialTheme.colorScheme.secondaryContainer
                                !covered && round.mismatchMs > 0 && (index == round.first || index == round.second) -> MaterialTheme.colorScheme.errorContainer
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
                    if (!covered) round.latestConcept?.let { concept ->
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
        dismissButton = { TextButton(onClick = { confirmExit = false }, modifier = Modifier.testTag("memory_continue")) { Text(if (isArabic) "متابعة" else "Continue") } }
    )
}

@Composable
private fun MemoryConceptReview(round: MemoryRoundState, isArabic: Boolean) {
    val concepts = remember(round) { round.learnedConcepts.asReversed() }
    if (concepts.isEmpty()) return
    var expanded by rememberSaveable(round.sessionId) { mutableStateOf(false) }
    Spacer(Modifier.height(16.dp))
    HorizontalDivider()
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().testTag("memory_review_toggle")
    ) {
        Text(when {
            expanded -> if (isArabic) "إخفاء المراجعة" else "Close review"
            isArabic -> "راجع المفاهيم التي طابقتها (${concepts.size})"
            else -> "Review your matches (${concepts.size})"
        })
    }
    if (expanded) {
        concepts.forEachIndexed { index, concept ->
            Column(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("memory_review_$index"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val label = if (isArabic) concept.labelAr else concept.labelEn
                Text("${concept.symbol}  $label", color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(if (isArabic) concept.factAr else concept.factEn, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
