package com.rtiqa.mobile.ui.games

import android.os.SystemClock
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.random.Random

@Composable
fun MathGameScreen(
    difficulty: GameDifficulty,
    ageGroup: AgeGroup = AgeGroup.JUNIORS,
    isArabic: Boolean,
    submissionResult: GameSubmissionResult? = null,
    onBack: () -> Unit,
    onSubmitRound: (GameRoundSubmission) -> Unit
) {
    fun tr(ar: String, en: String) = if (isArabic) ar else en
    var modeName by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf<String?>(null) }
    var seed by rememberSaveable(difficulty.name, ageGroup.name) { mutableIntStateOf(Random.nextInt()) }
    var sessionId by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf(UUID.randomUUID().toString()) }
    var answers by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf(intArrayOf()) }
    var times by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf(longArrayOf()) }
    var index by rememberSaveable(difficulty.name, ageGroup.name) { mutableIntStateOf(0) }
    var startedAt by rememberSaveable(difficulty.name, ageGroup.name) { mutableLongStateOf(0L) }
    var ended by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf(false) }
    var timeoutElapsed by rememberSaveable(difficulty.name, ageGroup.name) { mutableLongStateOf(0L) }
    var typed by rememberSaveable(difficulty.name, ageGroup.name) { mutableStateOf("") }
    var confirmExit by remember { mutableStateOf(false) }
    var submitted by remember(sessionId) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val submitLatest by rememberUpdatedState(onSubmitRound)
    val mode = modeName?.let { MathPlayMode.valueOf(it) }
    val base = remember(seed, difficulty, ageGroup) { AdaptiveGameEngine.generateMathRound(difficulty, ageGroup, Random(seed)) }
    val questions = remember(base, mode, answers, seed) {
        MathRoundRules.plan(base, mode ?: MathPlayMode.SPEED, answers, seed) { random ->
            AdaptiveGameEngine.generateMathProblem(difficulty, ageGroup, random)
        }
    }
    val q = questions.getOrNull(index)
    val selected = answers.getOrNull(index)
    val feedback = selected != null
    val activeElapsed = if (mode != null && !ended && !feedback) MathRoundRules.elapsedSince(startedAt, now) else 0L
    val remaining = MathRoundRules.remainingMillis(difficulty, times, activeElapsed)
    val streak = answers.indices.reversed().takeWhile { answers[it] == questions[it].correctAnswer }.size

    fun begin(newMode: MathPlayMode) {
        modeName = newMode.name
        now = SystemClock.elapsedRealtime()
        startedAt = now
    }
    fun reset() {
        modeName = null; seed = Random.nextInt(); sessionId = UUID.randomUUID().toString()
        answers = intArrayOf(); times = longArrayOf(); index = 0; ended = false
        timeoutElapsed = 0L; typed = ""; startedAt = 0L
    }
    fun expire(elapsed: Long) {
        timeoutElapsed = minOf(elapsed, MathRoundRules.remainingMillis(difficulty, times, 0))
        ended = true
    }
    fun answer(value: Int) {
        if (mode == null || ended || answers.size != index || q == null) return
        val elapsed = MathRoundRules.elapsedSince(startedAt, SystemClock.elapsedRealtime())
        if (mode == MathPlayMode.SPEED && MathRoundRules.remainingMillis(difficulty, times, elapsed) == 0L) {
            expire(elapsed); return
        }
        answers = answers + value
        times = times + elapsed.coerceAtLeast(1L)
    }
    fun requestExit() { if (mode != null && !ended) confirmExit = true else onBack() }
    BackHandler(enabled = mode != null && !ended) { requestExit() }
    if (confirmExit) {
        AlertDialog(onDismissRequest = { confirmExit = false },
            title = { Text(tr("مغادرة الجولة؟", "Leave round?")) },
            text = { Text(tr("لن تُحفظ الجولة غير المكتملة.", "This unfinished round will not be saved.")) },
            confirmButton = { TextButton(onClick = { confirmExit = false; onBack() }) { Text(tr("مغادرة", "Leave")) } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(tr("متابعة اللعب", "Keep playing")) } })
    }

    LaunchedEffect(mode, index, feedback, ended, sessionId) {
        if (mode == MathPlayMode.SPEED && !feedback && !ended) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                val elapsed = MathRoundRules.elapsedSince(startedAt, now)
                if (MathRoundRules.remainingMillis(difficulty, times, elapsed) == 0L) { expire(elapsed); break }
                delay(200)
            }
        }
    }
    // A restored screen can retry the same session ID; the existing repository deduplicates it.
    LaunchedEffect(ended, sessionId) {
        if (ended && !submitted && mode != null && submissionResult?.record?.sessionId != sessionId) {
            submitted = true
            submitLatest(MathRoundRules.buildSubmission(sessionId, difficulty, ageGroup, mode, questions, answers, times, timeoutElapsed))
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GamePlayTopBar(tr("سرعة الرياضيات والحساب", "Math Speed & Arithmetic"), difficulty, ageGroup, isArabic,
            streak, if (mode == MathPlayMode.SPEED && !ended) "${(remaining + 999) / 1000}s" else null,
            mode == MathPlayMode.SPEED && remaining <= 10_000, ::requestExit)
        Spacer(Modifier.height(12.dp))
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
            val saved = submissionResult?.takeIf { it.record.sessionId == sessionId }?.record
            if (mode == MathPlayMode.SPEED && saved != null && !saved.isVerified) {
                Text(if (saved.syncStatus == GameSyncStatus.SYNCED || saved.syncStatus == GameSyncStatus.LOCAL_ONLY)
                    tr("نتيجة تدريب غير معتمدة كتحدٍ.", "Practice result; not a verified challenge.")
                else tr("النتيجة والمكافآت مؤقتة حتى يتحقق الخادم منها.", "Score and rewards are provisional until server verification."),
                    style = MaterialTheme.typography.bodySmall)
            }
            GameVerifiedResultCard(submissionResult?.takeIf { it.record.sessionId == sessionId }, isArabic, GameType.MATH_SPEED, ::reset, onBack)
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
                            enabled = !feedback, label = { Text(tr("الإجابة", "Answer")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().testTag("math_typed_answer"))
                    }
                    Button(onClick = { MathRoundRules.parseAnswer(typed)?.let(::answer) }, enabled = !feedback && MathRoundRules.parseAnswer(typed) != null,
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
                                Button(onClick = { answer(option) }, enabled = !feedback, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("math_option_${rowIndex * 2 + colIndex}"),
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
                            Button(onClick = {
                                if (answers.size != index + 1 || ended) return@Button
                                if (index == questions.lastIndex) ended = true else {
                                    index++; typed = ""; now = SystemClock.elapsedRealtime(); startedAt = now
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("math_next_btn")) {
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
