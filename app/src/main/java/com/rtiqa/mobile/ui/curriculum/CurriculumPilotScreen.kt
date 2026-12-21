package com.rtiqa.mobile.ui.curriculum

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rtiqa.core.data.datastore.dataStore
import com.rtiqa.feature.lessons.LessonConceptStep
import com.rtiqa.mobile.ui.screens.rememberTutorReader
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private val PilotProgressSaver = listSaver<PilotProgress, Int>(
    save = { listOf(it.stage, it.visitedMask, it.focusedRegion, it.choice, it.firstTryCorrect, it.attempts) },
    restore = { PilotProgress(it[0], it[1], it[2], it[3], it[4], it[5]) }
)

@Composable
internal fun CurriculumPilotScreen(isArabic: Boolean, userId: String?, writeScope: CoroutineScope, onBack: () -> Unit) {
    val context = LocalContext.current
    val lessons = remember(context) { loadCurriculumPilots(context.assets) }
    var selected by rememberSaveable(userId) { mutableStateOf<String?>(null) }
    var unavailable by remember(isArabic) { mutableStateOf(false) }
    val speak = rememberTutorReader(isArabic, interrupt = true) { unavailable = true }
    val lesson = lessons.firstOrNull { it.id == selected }
    CompositionLocalProvider(LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        if (lesson == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton(onClick = onBack) { Text(if (isArabic) "رجوع" else "Back") }
                Text(if (isArabic) "تعلّم في رتقاء" else "Learn with Rtiqa", style = MaterialTheme.typography.headlineMedium)
                Text(if (isArabic) "دروس تجريبية • تعمل دون إنترنت • غير معتمدة للنشر"
                    else "Draft lessons · offline · not approved for publication", style = MaterialTheme.typography.bodyMedium)
                if (lessons.size != 2) Text(if (isArabic) "بعض النماذج غير متاحة على هذا الجهاز." else "Some previews could not be loaded.")
                lessons.forEach { item ->
                    Card(onClick = { selected = item.id }, modifier = Modifier.fillMaxWidth().testTag("pilot_entry_${item.id}"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(item.subtitle.text(isArabic), style = MaterialTheme.typography.labelMedium)
                            Text(item.title(isArabic), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(if (isArabic) "ابدأ أو استأنف الدرس" else "Start or resume lesson")
                        }
                    }
                }
            }
        } else {
            key(userId, lesson.id) {
                val store = context.applicationContext.dataStore
                // Identical account/guest scope and serialized checkpoint writes as the earlier Ohm pilot.
                val pref = remember(userId, lesson.id) {
                    stringPreferencesKey("lesson_pilot.blocks.v2.${lesson.id}.${userId?.let { "account.$it" } ?: "guest"}")
                }
                var storageUnavailable by remember(pref) { mutableStateOf(false) }
                val checkpoint by produceState<String?>(null, store, pref) {
                    value = try {
                        store.updateData { it }[pref].orEmpty()
                    } catch (_: IOException) {
                        storageUnavailable = true
                        ""
                    }
                }
                val initial = checkpoint
                if (initial == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    CurriculumPilotContent(lesson, isArabic, onBack = { speak(""); selected = null },
                        onSpeak = { unavailable = false; speak(it) }, speechUnavailable = unavailable,
                        initialCheckpoint = initial, storageUnavailable = storageUnavailable,
                        onCheckpoint = { next ->
                            writeScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    store.edit { it[pref] = next }
                                    storageUnavailable = false
                                } catch (_: IOException) {
                                    storageUnavailable = true
                                }
                            }
                        })
                }
            }
        }
    }
}

@Composable
internal fun CurriculumPilotContent(
    lesson: CurriculumPilot,
    isArabic: Boolean,
    onBack: () -> Unit,
    onSpeak: (String) -> Unit,
    speechUnavailable: Boolean = false,
    initialCheckpoint: String = "",
    storageUnavailable: Boolean = false,
    onCheckpoint: (String) -> Unit = {}
) {
    fun tr(ar: String, en: String) = if (isArabic) ar else en
    var progress by rememberSaveable(lesson.id, stateSaver = PilotProgressSaver) {
        mutableStateOf(PilotProgress.decode(initialCheckpoint, lesson))
    }
    fun save(next: PilotProgress) {
        progress = next
        onCheckpoint(next.encode(lesson))
    }
    val block = lesson.blocks.getOrNull(progress.stage)
    CompositionLocalProvider(LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = onBack, modifier = Modifier.testTag("pilot_back")) { Text(tr("رجوع","Back")) }
                Text(lesson.subtitle.text(isArabic), Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
            }
            Text(lesson.title(isArabic), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(progress = { progress.stage.toFloat() / lesson.blocks.size },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).testTag("pilot_progress"))
            Text(if (block == null) tr("مسودة • اكتمل الدرس","Draft · Lesson complete") else
                tr("مسودة • الخطوة ${progress.stage + 1} من ${lesson.blocks.size}", "Draft · Step ${progress.stage + 1} of ${lesson.blocks.size}"),
                style = MaterialTheme.typography.labelMedium)
            // Fixed navigation keeps Continue reachable even at 360 dp or with enlarged text.
            key(block?.id ?: "finished") {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (storageUnavailable) Text(tr("تعذّر حفظ التقدم؛ يمكنك متابعة التعلم.","Progress could not be saved. Keep learning."),
                        style = MaterialTheme.typography.bodySmall)
                    if (speechUnavailable) Text(tr("الصوت المحلي غير متوفر لهذه اللغة على جهازك. تابع بالنص والصورة.",
                        "An installed offline voice is unavailable. Continue with text and illustrations."),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("pilot_speech_unavailable"))
                    when (block) {
                        null -> {
                            Card(Modifier.fillMaxWidth().testTag("pilot_finished"),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(tr("أحسنت! أتقنت أسئلة الدرس.","Well done! You mastered the lesson checks."),
                                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text(tr("إجابات صحيحة من أول محاولة: ${progress.firstTryCorrect} من ${lesson.quizCount}",
                                        "Correct on first try: ${progress.firstTryCorrect} of ${lesson.quizCount}"))
                                    lesson.takeaways(isArabic).forEach { Text(it) }
                                    OutlinedButton(onClick = { onSpeak(lesson.takeaways(isArabic).joinToString(". ")) }) {
                                        Text(tr("استمع إلى الخلاصة","Listen to the recap"))
                                    }
                                }
                            }
                        }
                        is PilotBlock.Explanation -> StepCard(block.step, block.voice, isArabic, onSpeak)
                        is PilotBlock.Explore -> {
                            StepCard(block.step, block.voice, isArabic, onSpeak)
                            Text(tr("المس أجزاء الجسم لتكتشفها","Tap the body regions to explore"),
                                style = MaterialTheme.typography.titleMedium)
                            BodyExplorer(progress, block.regions, isArabic, block.alt.text(isArabic)) { index ->
                                save(progress.visit(index, lesson))
                                val region = block.regions[index]
                                onSpeak("${region.label(isArabic)}. ${region.description(isArabic)}")
                            }
                            Text(tr("اكتشفت ${progress.visitedCount} من ${block.regions.size} أجزاء",
                                "Explored ${progress.visitedCount} of ${block.regions.size} regions"),
                                modifier = Modifier.testTag("pilot_explored"))
                            block.regions.getOrNull(progress.focusedRegion)?.let { region ->
                                Feedback(region.description(isArabic), true)
                            }
                        }
                        is PilotBlock.Formula -> {
                            StepCard(block.step, block.voice, isArabic, onSpeak)
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(block.formula, Modifier.padding(20.dp).testTag("pilot_formula")
                                    .semantics { contentDescription = block.voice.text(isArabic) },
                                    style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr),
                                    textAlign = TextAlign.Center)
                            }
                            Text(block.voice.text(isArabic))
                        }
                        is PilotBlock.Simulation -> {
                            OutlinedButton(onClick = { onSpeak(block.alt.text(isArabic)) }) { Text(tr("استمع إلى وصف الدائرة","Listen to the circuit description")) }
                            OhmsLawLab(block.trial, isArabic, description = block.alt.text(isArabic)) { setting ->
                                onSpeak("")
                                save(progress.recordSimulation(lesson, setting))
                            }
                        }
                        is PilotBlock.Prediction -> {
                            Text(tr("توقّع ثم جرّب","Predict, then experiment"), style = MaterialTheme.typography.titleLarge)
                            val options = if (isArabic) block.choicesAr else block.choicesEn
                            Question(block.prompt.text(isArabic), options, progress.choice, isArabic, onSpeak) { index ->
                                save(progress.choose(index, lesson))
                            }
                        }
                        is PilotBlock.Quiz -> {
                            Text(tr("تحقق من فهمك","Check your understanding"), style = MaterialTheme.typography.titleMedium)
                            val q = block.question
                            val correct = progress.canAdvance(lesson)
                            Question(q.localizedQuestion(isArabic), q.localizedOptions(isArabic), progress.choice, isArabic, onSpeak,
                                enabled = !correct) { index ->
                                save(progress.choose(index, lesson))
                                val feedback = if (progress.canAdvance(lesson)) tr("أحسنت! ","Well done! ") + q.localizedExplanation(isArabic).orEmpty()
                                else tr("حاول مرة أخرى. ","Try again. ") + q.localizedHint(isArabic).orEmpty()
                                onSpeak(feedback)
                            }
                            if (progress.choice >= 0) Feedback(
                                if (correct) tr("أحسنت! ","Well done! ") + q.localizedExplanation(isArabic).orEmpty()
                                else tr("حاول مرة أخرى. ","Try again. ") + q.localizedHint(isArabic).orEmpty(),
                                correct, if (correct) "pilot_correct" else "pilot_retry"
                            )
                        }
                    }
                }
            }
            when {
                block == null -> Button(onClick = { onSpeak(""); save(PilotProgress()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pilot_restart")) { Text(tr("أعد التجربة","Try again")) }
                block !is PilotBlock.Simulation -> Button(onClick = { onSpeak(""); save(progress.advance(lesson)) },
                    enabled = progress.canAdvance(lesson), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pilot_next")) {
                    Text(if (progress.stage == lesson.blocks.lastIndex) tr("أنهِ الدرس","Finish lesson") else tr("تابع","Continue"))
                }
            }
        }
    }
}

@Composable
private fun StepCard(step: LessonConceptStep, voice: PilotNarration, isArabic: Boolean, onSpeak: (String) -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(step.localizedTitle(isArabic), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("pilot_step_title"))
            Text(step.localizedBody(isArabic), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("pilot_step_content"))
            OutlinedButton(onClick = { onSpeak(voice.text(isArabic)) }, modifier = Modifier.testTag("pilot_listen")) {
                Text(if (isArabic) "استمع إلى الشرح" else "Listen to the explanation")
            }
        }
    }
}

@Composable
private fun Question(prompt: String, options: List<String>, selected: Int, arabic: Boolean, onSpeak: (String) -> Unit,
    enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Text(prompt, style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("pilot_question"))
    OutlinedButton(onClick = { onSpeak((listOf(prompt) + options).joinToString(". ")) }, modifier = Modifier.testTag("pilot_listen")) {
        Text(if (arabic) "استمع إلى السؤال والخيارات" else "Listen to the question and choices")
    }
    options.forEachIndexed { index, option ->
        val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pilot_option_$index")
        if (index == selected) Button(onClick = { onSelect(index) }, enabled = enabled, modifier = modifier) { Text(option) }
        else OutlinedButton(onClick = { onSelect(index) }, enabled = enabled, modifier = modifier) { Text(option) }
    }
}

@Composable
private fun Feedback(text: String, correct: Boolean, tag: String = "pilot_feedback") {
    Surface(color = if (correct) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp)) {
        Text(text, Modifier.fillMaxWidth().padding(12.dp).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge)
    }
}
/** Original schematic, drawn locally. The buttons below are equivalent accessible touch targets. */
@Composable
private fun BodyExplorer(progress: PilotProgress, regions: List<PilotRegion>, arabic: Boolean, description: String, onRegion: (Int) -> Unit) {
    val muted = Color(0xFFB9D2D1)
    val dark = Color(0xFF194D57)
    val accent = Color(0xFF137D83)
    val skin = Color(0xFFFFBE80)
    val background = Color(0xFFE5F5F4)
    Canvas(
        Modifier.fillMaxWidth().height(228.dp).clip(RoundedCornerShape(20.dp)).background(background)
            .testTag("pilot_body_diagram").semantics { contentDescription = description }
            .pointerInput(onRegion) {
                detectTapGestures { pos ->
                    if (size.width > 0 && size.height > 0) {
                        bodyRegionAt(pos.x / size.width, pos.y / size.height)?.let(onRegion)
                    }
                }
            }
    ) {
        fun point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun color(index: Int, normal: Color) = when {
            progress.focusedRegion == index -> accent
            (progress.visitedMask and (1 shl index)) != 0 -> normal
            else -> muted
        }
        val stroke = size.height * 0.077f
        val limbColor = color(2, Color(0xFF418BB2))
        drawLine(limbColor, point(0.39f,0.39f), point(0.23f,0.57f), stroke, StrokeCap.Round)
        drawLine(limbColor, point(0.61f,0.39f), point(0.77f,0.57f), stroke, StrokeCap.Round)
        drawLine(limbColor, point(0.44f,0.60f), point(0.42f,0.87f), stroke, StrokeCap.Round)
        drawLine(limbColor, point(0.56f,0.60f), point(0.58f,0.87f), stroke, StrokeCap.Round)
        drawRoundRect(color(1, Color(0xFF60B89D)), point(0.38f,0.32f), Size(size.width*0.24f,size.height*0.32f),
            CornerRadius(size.height*0.075f,size.height*0.075f))
        drawCircle(color(0,skin), radius = size.height*0.122f, center = point(0.50f,0.17f))
        val faceRadius = size.height*0.012f
        val eyeOffset = size.height*0.043f
        val center = point(0.50f,0.17f)
        drawCircle(dark, faceRadius, Offset(center.x-eyeOffset,center.y-size.height*0.017f))
        drawCircle(dark, faceRadius, Offset(center.x+eyeOffset,center.y-size.height*0.017f))
        drawArc(dark, 15f, 150f, false, Offset(center.x-size.height*0.035f,center.y+size.height*0.006f),
            Size(size.height*0.07f,size.height*0.046f), style=Stroke(width=size.height*0.008f,cap=StrokeCap.Round))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        regions.forEachIndexed { index, region ->
            OutlinedButton(onClick = { onRegion(index) }, modifier = Modifier.weight(1f).testTag("pilot_region_${region.id}")) {
                Text(region.label(arabic), textAlign = TextAlign.Center)
            }
        }
    }
}
