package com.rtiqa.mobile.ui.curriculum

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rtiqa.mobile.ui.screens.rememberTutorReader

private val PilotProgressSaver = listSaver<PilotProgress, Int>(
    save = { listOf(it.stage, it.visitedMask, it.focusedRegion, it.choice) },
    restore = { PilotProgress(it[0], it[1], it[2], it[3]) }
)

@Composable
internal fun CurriculumPilotScreen(isArabic: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val lesson = remember(context) { loadCurriculumPilot(context.assets) }
    var unavailable by remember(isArabic) { mutableStateOf(false) }
    // The existing device-local reader refuses network-only or missing voices.
    val speak = rememberTutorReader(isArabic, interrupt = true) { unavailable = true }
    if (lesson == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (isArabic) "تعذّر فتح نموذج الدرس على هذا الجهاز." else "This lesson preview could not be opened.")
            OutlinedButton(onClick = onBack) { Text(if (isArabic) "رجوع" else "Back") }
        }
    } else {
        CurriculumPilotContent(
            lesson = lesson,
            isArabic = isArabic,
            onBack = { speak(""); onBack() },
            onSpeak = { text -> unavailable = false; speak(text) },
            speechUnavailable = unavailable
        )
    }
}

@Composable
internal fun CurriculumPilotContent(
    lesson: CurriculumPilot,
    isArabic: Boolean,
    onBack: () -> Unit,
    onSpeak: (String) -> Unit,
    speechUnavailable: Boolean = false
) {
    fun tr(ar: String, en: String) = if (isArabic) ar else en
    var progress by rememberSaveable(lesson.id, stateSaver = PilotProgressSaver) { mutableStateOf(PilotProgress()) }
    val scroll = rememberScrollState()
    // Go to the top of the new teaching step rather than leaving a learner at the old scroll position.
    LaunchedEffect(progress.stage) { scroll.scrollTo(0) }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .verticalScroll(scroll).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton(onClick = onBack, modifier = Modifier.testTag("pilot_back")) { Text(tr("رجوع","Back")) }
            Text(tr("العلوم • الصف الأول","Science · Grade 1"), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(tr("نموذج للمراجعة فقط، غير معتمد للنشر","Preview for review only, not approved for publication"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(lesson.title(isArabic), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        LinearProgressIndicator(
            progress = { progress.stage.toFloat() / PilotProgress.COMPLETE },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).testTag("pilot_progress")
        )

        if (progress.finished) {
            Card(Modifier.fillMaxWidth().testTag("pilot_finished"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("أحسنت! أكملت تجربة الدرس.","Well done! You completed the lesson preview."),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(tr("تعرفت على الأجزاء الثلاثة وأجبت عن سؤالَي الفهم.","You explored all three body regions and answered both understanding checks."))
                    lesson.payload.localizedTakeaways(isArabic).forEach { Text(it) }
                    OutlinedButton(onClick = { onSpeak(tr("أحسنت! أكملت تجربة الدرس.","Well done! You completed the lesson preview.")) }) { Text(tr("استمع للنتيجة","Listen to the result")) }
                    Button(onClick = { onSpeak(""); progress = PilotProgress() }, modifier = Modifier.fillMaxWidth().testTag("pilot_restart")) {
                        Text(tr("أعد التجربة","Try again"))
                    }
                }
            }
            return@Column
        }

        if (progress.stage < PilotProgress.FIRST_QUESTION) {
            val step = lesson.payload.steps[progress.stage]
            val voice = lesson.narration[progress.stage].text(isArabic)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(step.localizedTitle(isArabic), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.testTag("pilot_step_title"))
                    Text(step.localizedBody(isArabic), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("pilot_step_content"))
                    OutlinedButton(onClick = { onSpeak(voice) }, modifier = Modifier.testTag("pilot_listen")) {
                        Text(tr("استمع إلى الشرح","Listen to the explanation"))
                    }
                }
            }
            if (progress.stage == PilotProgress.EXPLORE) {
                Text(tr("المس الرأس والجذع والأطراف لتكتشفها","Tap the head, torso and limbs to explore them"),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                BodyExplorer(progress, lesson.regions, isArabic) { index ->
                    progress = progress.visit(index)
                    val region = lesson.regions[index]
                    onSpeak("${region.label(isArabic)}. ${region.description(isArabic)}")
                }
                Text(tr("اكتشفت ${progress.visitedCount} من 3 أجزاء","Explored ${progress.visitedCount} of 3 regions"),
                    modifier = Modifier.testTag("pilot_explored"), style = MaterialTheme.typography.bodyMedium)
                if (progress.focusedRegion in lesson.regions.indices) {
                    val region = lesson.regions[progress.focusedRegion]
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Text(region.description(isArabic), Modifier.fillMaxWidth().padding(12.dp),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        } else {
            val questionIndex = progress.stage - PilotProgress.FIRST_QUESTION
            val question = lesson.payload.checkpoints[questionIndex]
            key(questionIndex) {
                Text(tr("تحقق من فهمك","Check your understanding"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(question.localizedQuestion(isArabic), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.testTag("pilot_question"))
                OutlinedButton(onClick = { onSpeak((listOf(question.localizedQuestion(isArabic)) +
                    question.localizedOptions(isArabic)).joinToString(". ")) }, modifier = Modifier.testTag("pilot_listen")) {
                    Text(tr("استمع إلى السؤال والخيارات","Listen to the question and choices"))
                }
                fun select(index: Int, option: String) {
                    progress = progress.choose(index)
                    val feedback = if (progress.canAdvance(lesson)) tr("أحسنت! ","Well done! ") + question.localizedExplanation(isArabic).orEmpty()
                        else tr("حاول مرة أخرى. ","Try again. ") + question.localizedHint(isArabic).orEmpty()
                    onSpeak("$option. $feedback")
                }
                question.localizedOptions(isArabic).forEachIndexed { index, option ->
                    val chosen = progress.choice == index
                    if (chosen) {
                        Button(onClick = { select(index, option) },
                            modifier = Modifier.fillMaxWidth().testTag("pilot_option_$index")) { Text(option) }
                    } else {
                        OutlinedButton(onClick = { select(index, option) },
                            modifier = Modifier.fillMaxWidth().testTag("pilot_option_$index")) { Text(option) }
                    }
                }
                if (progress.choice >= 0) {
                    val correct = progress.canAdvance(lesson)
                    Surface(color = if (correct) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp)) {
                        Text(
                            if (correct) tr("أحسنت! ","Well done! ") + question.localizedExplanation(isArabic).orEmpty()
                            else tr("حاول مرة أخرى. ","Try again. ") + question.localizedHint(isArabic).orEmpty(),
                            Modifier.fillMaxWidth().padding(12.dp).testTag(if (correct) "pilot_correct" else "pilot_retry"),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
        if (speechUnavailable) {
            Text(tr("الصوت المحلي غير متوفر لهذه اللغة على جهازك. يمكنك متابعة الدرس بالنص والصورة.",
                "An installed offline voice is unavailable for this language. Continue with text and the illustration."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("pilot_speech_unavailable"))
        }
        Button(
            onClick = { onSpeak(""); progress = progress.advance(lesson) },
            enabled = progress.canAdvance(lesson),
            modifier = Modifier.fillMaxWidth().testTag("pilot_next")
        ) { Text(if (progress.stage == PilotProgress.COMPLETE - 1) tr("أنهِ الدرس","Finish lesson") else tr("تابع","Continue")) }
        Spacer(Modifier.height(12.dp))
    }
}

/** Original schematic, drawn locally. The buttons below are equivalent accessible touch targets. */
@Composable
private fun BodyExplorer(progress: PilotProgress, regions: List<PilotRegion>, arabic: Boolean, onRegion: (Int) -> Unit) {
    val muted = Color(0xFFB9D2D1)
    val dark = Color(0xFF194D57)
    val accent = Color(0xFF137D83)
    val skin = Color(0xFFFFBE80)
    val background = Color(0xFFE5F5F4)
    Canvas(
        Modifier.fillMaxWidth().height(228.dp).clip(RoundedCornerShape(20.dp)).background(background)
            .testTag("pilot_body_diagram")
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
