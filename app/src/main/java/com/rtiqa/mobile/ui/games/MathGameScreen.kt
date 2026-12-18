package com.rtiqa.mobile.ui.games

import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.UUID
import kotlin.random.Random

@Composable
fun MathGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit,
    draftStore: MathRoundDraftStore? = null,
    draftKey: MathDraftKey? = null,
    onSubmitPersistedRound: (suspend (GameRoundSubmission) -> GameSubmissionResult)? = null
) {
    require((draftStore == null) == (draftKey == null))
    fun tr(ar: String, en: String) = if (isArabic) ar else en
    val context = LocalContext.current
    val bootCount = remember(context) {
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)
    }
    val scope = rememberCoroutineScope()
    var checkpoint by remember(draftKey, difficulty, ageGroup) { mutableStateOf<MathRoundCheckpoint?>(null) }
    var loading by remember(draftKey, difficulty, ageGroup) { mutableStateOf(draftStore != null) }
    var loadFailed by remember(draftKey) { mutableStateOf(false) }
    var loadAttempt by remember(draftKey) { mutableIntStateOf(0) }
    var busy by remember(draftKey) { mutableStateOf(false) }
    var saveFailed by remember(draftKey) { mutableStateOf(false) }
    var confirmExit by remember(draftKey) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val submitLatest by rememberUpdatedState(onSubmitRound)
    val submitPersistedLatest by rememberUpdatedState(onSubmitPersistedRound)

    LaunchedEffect(draftStore, draftKey, loadAttempt) {
        if (draftStore != null && draftKey != null) {
            loading = true
            loadFailed = false
            try {
                val loaded = draftStore.load(draftKey)
                now = SystemClock.elapsedRealtime()
                val restored = loaded?.restore(now, bootCount)
                if (loaded != null && restored != null && restored != loaded) {
                    draftStore.save(draftKey, loaded, restored)
                }
                checkpoint = restored
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            } finally {
                loading = false
            }
        }
    }
    if (loading || loadFailed) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) {
                CircularProgressIndicator()
                Text(tr("جارٍ استعادة الجولة", "Restoring your round"))
            } else {
                Text(tr("تعذر استعادة الجولة المحفوظة. لم تُحذف بياناتك.", "Could not restore the saved round. Your data was not deleted."))
                Button(onClick = { loadAttempt++ }) { Text(tr("إعادة المحاولة", "Retry")) }
                TextButton(onClick = onBack) { Text(tr("رجوع", "Back")) }
            }
        }
        return
    }

    val state = checkpoint
    val mode = state?.mode
    val seed = state?.seed ?: 0
    val sessionId = state?.sessionId.orEmpty()
    val answers = remember(state?.answers) { state?.answers?.toIntArray() ?: intArrayOf() }
    val times = remember(state?.times) { state?.times?.toLongArray() ?: longArrayOf() }
    val index = state?.index ?: 0
    val ended = state?.ended == true
    val timed = state?.timed == true
    var typed by remember(sessionId, index) { mutableStateOf("") }
    var submitted by remember(sessionId) { mutableStateOf(false) }
    var submissionFailed by remember(sessionId) { mutableStateOf(false) }
    var submissionAttempt by remember(sessionId) { mutableIntStateOf(0) }
    var persistedResult by remember(sessionId) { mutableStateOf<GameSubmissionResult?>(null) }
    val visibleResult = submissionResult?.takeIf { it.record.sessionId == sessionId } ?: persistedResult

    val base = remember(seed, difficulty, ageGroup) { AdaptiveGameEngine.generateMathRound(difficulty, ageGroup, Random(seed)) }
    val questions = remember(base, mode, answers, seed) {
        MathRoundRules.plan(base, mode ?: MathPlayMode.SPEED, answers, seed) { random ->
            AdaptiveGameEngine.generateMathProblem(difficulty, ageGroup, random)
        }
    }
    val q = questions.getOrNull(index)
    val selected = answers.getOrNull(index)
    val feedback = selected != null
    val activeElapsed = if (state != null && !ended && !feedback) MathRoundRules.elapsedSince(state.startedAt, now) else 0L
    val remaining = MathRoundRules.remainingMillis(difficulty, times, activeElapsed)
    val streak = answers.indices.reversed().takeWhile { answers[it] == questions[it].correctAnswer }.size

    // Do not expose a new answer, question, or finish action before its checkpoint commits.
    fun transition(next: MathRoundCheckpoint?, after: () -> Unit = {}) {
        if (busy) return
        val previous = checkpoint
        saveFailed = false
        if (draftStore == null || draftKey == null) {
            checkpoint = next
            after()
            return
        }
        busy = true
        scope.launch {
            try {
                if (next != null) draftStore.save(draftKey, previous, next)
                else if (previous != null) draftStore.remove(draftKey, previous)
                checkpoint = next
                after()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed = true
            } finally {
                busy = false
            }
        }
    }
    fun begin(newMode: MathPlayMode) {
        if (checkpoint != null || busy) return
        now = SystemClock.elapsedRealtime()
        transition(MathRoundCheckpoint(UUID.randomUUID().toString(), Random.nextInt(), newMode, startedAt = now, bootCount = bootCount))
    }
    fun reset() {
        if (checkpoint?.ended != true || visibleResult == null) return
        transition(null)
    }
    fun expire(elapsed: Long) {
        val current = checkpoint ?: return
        if (!busy && current.timed && !current.ended && !current.feedback) transition(current.expire(difficulty, elapsed))
    }
    fun answer(value: Int) {
        val current = checkpoint ?: return
        if (busy || current.ended || current.feedback || current.index != index || q == null) return
        val elapsed = MathRoundRules.elapsedSince(current.startedAt, SystemClock.elapsedRealtime())
        if (current.timed && MathRoundRules.remainingMillis(difficulty, current.times.toLongArray(), elapsed) == 0L) {
            expire(elapsed); return
        }
        transition(current.recordAnswer(value, elapsed))
    }
    fun advance() {
        val current = checkpoint ?: return
        if (busy || current.ended || !current.feedback || current.index != index) return
        now = SystemClock.elapsedRealtime()
        transition(current.advance(questions.size, now))
    }
    fun requestExit() {
        if (busy) return
        if (checkpoint?.ended == false) confirmExit = true
        else if (checkpoint?.ended == true && visibleResult != null) transition(null, onBack)
        else onBack()
    }
    BackHandler(enabled = checkpoint != null || busy) { requestExit() }
    if (confirmExit) {
        AlertDialog(onDismissRequest = { confirmExit = false },
            title = { Text(tr("مغادرة الجولة؟", "Leave round?")) },
            text = { Text(tr("حُفظت إجاباتك المؤكدة. يمكنك متابعة الجولة من هذا الحساب والمستوى. يستمر وقت التحدي إذا كنت في سؤال نشط.",
                "Your confirmed answers are saved. Resume with this account and level. The challenge clock continues while a question is active.")) },
            confirmButton = { TextButton(onClick = { confirmExit = false; onBack() }) { Text(tr("مغادرة", "Leave")) } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(tr("متابعة اللعب", "Keep playing")) } })
    }

    LaunchedEffect(timed, index, feedback, ended, sessionId, busy, saveFailed) {
        if (timed && !feedback && !ended && !busy && !saveFailed) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                val current = checkpoint ?: break
                val elapsed = MathRoundRules.elapsedSince(current.startedAt, now)
                if (MathRoundRules.remainingMillis(difficulty, current.times.toLongArray(), elapsed) == 0L) { expire(elapsed); break }
                delay(200)
            }
        }
    }
    // Keep the terminal checkpoint until a local result is acknowledged. A process
    // death between the two writes replays the same session ID, not a second reward.
    LaunchedEffect(ended, sessionId, submissionAttempt) {
        val completed = checkpoint
        if (completed != null && completed.ended && !submitted && visibleResult == null) {
            submissionFailed = false
            val submission = MathRoundRules.buildSubmission(sessionId, difficulty, ageGroup,
                completed.scoringMode, questions, answers, times, completed.timeoutElapsed)
            try {
                val durableSubmit = submitPersistedLatest
                if (durableSubmit != null) persistedResult = durableSubmit(submission)
                else submitLatest(submission)
                submitted = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                submissionFailed = true
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GamePlayTopBar(tr("سرعة الرياضيات والحساب", "Math Speed & Arithmetic"), difficulty, ageGroup, isArabic,
            streak, if (timed && !ended) "${(remaining + 999) / 1000}s" else null,
            timed && remaining <= 10_000, ::requestExit)
        Spacer(Modifier.height(12.dp))
        if (saveFailed) {
            Text(tr("تعذر حفظ التغيير؛ بقي آخر تقدم محفوظًا.", "Could not save the change; your last checkpoint is safe."), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { saveFailed = false; loadAttempt++ }) { Text(tr("استعادة آخر حفظ", "Reload last checkpoint")) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (mode == MathPlayMode.SPEED && !timed) {
            Text(tr("استؤنفت الجولة كتدريب دون مكافأة تحدٍّ.", "This round was resumed as practice without challenge rewards."),
                style = MaterialTheme.typography.bodySmall)
        }
        if (mode == null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("اختر أسلوب اللعب", "Choose your play mode"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(tr("الدقة أولًا، والسرعة تأتي بالممارسة.", "Build accuracy first; speed comes with practice."))
                MathModeCard(tr("تحدي السرعة", "Speed challenge"), tr("جولة محددة الوقت مع نتيجة ومكافآت تخضع للتحقق.", "A timed round with score and rewards subject to verification."), "math_mode_speed") { begin(MathPlayMode.SPEED) }
                MathModeCard(tr("تدريب حر", "Free practice"), tr("تعلّم دون مؤقت مع شرح كل إجابة.", "Learn without a timer, with explanations after each answer."), "math_mode_practice") { begin(MathPlayMode.PRACTICE) }
                MathModeCard(tr("إتقان المهارات", "Skill mastery"), tr("اكتب الإجابة، وتدرّب مجددًا على المهارة التي أخطأت فيها.", "Type your answer and revisit a skill you missed."), "math_mode_mastery") { begin(MathPlayMode.MASTERY) }
            }
        } else if (ended || q == null) {
            val correct = answers.indices.count { answers[it] == questions[it].correctAnswer }
            if (answers.size < questions.size) Text(tr("انتهى الوقت — ستُسجل النتيجة كتدريب.", "Time expired — this round will be recorded as practice."))
            else Text(tr("أجبت بشكل صحيح عن $correct من ${questions.size}.", "You answered $correct of ${questions.size} correctly."))
            if (mode != MathPlayMode.SPEED) Text(tr("التدريب لا يمنح عملات التحدي.", "Practice does not award challenge coins."), style = MaterialTheme.typography.bodySmall)
            val saved = visibleResult?.record
            if (mode == MathPlayMode.SPEED && saved != null && !saved.isVerified) {
                Text(if (saved.syncStatus == GameSyncStatus.SYNCED || saved.syncStatus == GameSyncStatus.LOCAL_ONLY)
                    tr("نتيجة تدريب غير معتمدة كتحدٍ.", "Practice result; not a verified challenge.")
                else tr("النتيجة والمكافآت مؤقتة حتى يتحقق الخادم منها.", "Score and rewards are provisional until server verification."),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (submissionFailed) {
                Text(tr("تعذر حفظ النتيجة. الجولة محفوظة ويمكن إعادة المحاولة.", "Could not save the result. Your round is saved and can be retried."),
                    color = MaterialTheme.colorScheme.error)
                Button(onClick = { submissionAttempt++ }, modifier = Modifier.testTag("math_retry_result")) { Text(tr("إعادة المحاولة", "Retry")) }
            } else GameVerifiedResultCard(visibleResult, isArabic, GameType.MATH_SPEED, ::reset, ::requestExit)
        } else {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("السؤال ${index + 1} / ${questions.size}", "Question ${index + 1} / ${questions.size}"), style = MaterialTheme.typography.bodyMedium)
                    Text(tr(q.topicTagAr, q.topicTagEn), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                LinearProgressIndicator(progress = { answers.size.toFloat() / questions.size }, modifier = Modifier.fillMaxWidth())
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(tr(q.questionAr, q.questionEn), fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                if (mode == MathPlayMode.MASTERY) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(value = typed, onValueChange = { if (it.length <= 12) typed = it }, singleLine = true,
                            enabled = !feedback && !busy, label = { Text(tr("الإجابة", "Answer")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().testTag("math_typed_answer"))
                    }
                    Button(onClick = { MathRoundRules.parseAnswer(typed)?.let(::answer) }, enabled = !feedback && !busy && MathRoundRules.parseAnswer(typed) != null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("math_submit_answer")) { Text(tr("تحقق من الإجابة", "Check answer")) }
                } else {
                    q.options.chunked(2).forEachIndexed { rowIndex, row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEachIndexed { colIndex, option ->
                                val optionLabel = when {
                                    feedback && option == q.correctAnswer -> "✓ $option"
                                    feedback && option == selected -> "✗ $option"
                                    else -> "$option"
                                }
                                Button(onClick = { answer(option) }, enabled = !feedback && !busy, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("math_option_${rowIndex * 2 + colIndex}"),
                                    shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(
                                        disabledContainerColor = when { option == q.correctAnswer -> MaterialTheme.colorScheme.tertiaryContainer; option == selected -> MaterialTheme.colorScheme.errorContainer; else -> MaterialTheme.colorScheme.surfaceVariant },
                                        disabledContentColor = when { option == q.correctAnswer -> MaterialTheme.colorScheme.onTertiaryContainer; option == selected -> MaterialTheme.colorScheme.onErrorContainer; else -> MaterialTheme.colorScheme.onSurfaceVariant })) {
                                    Text(optionLabel, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                if (feedback) {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (selected == q.correctAnswer) tr("✓ إجابة صحيحة", "✓ Correct") else tr("الإجابة الصحيحة: ${q.correctAnswer}", "Correct answer: ${q.correctAnswer}"), fontWeight = FontWeight.Bold)
                            Text(tr(q.explanationAr, q.explanationEn))
                            Button(onClick = ::advance, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("math_next_btn")) {
                                Text(if (index == questions.lastIndex) tr("عرض النتيجة", "Finish round") else tr("السؤال التالي", "Next question"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MathModeCard(title: String, description: String, tag: String, onStart: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(description, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { Text(title) }
        }
    }
}
