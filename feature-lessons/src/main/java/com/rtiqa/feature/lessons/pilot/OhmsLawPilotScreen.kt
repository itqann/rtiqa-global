package com.rtiqa.feature.lessons.pilot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.rtiqa.core.design.accessibility.RdsAccessibility.rdsHeaderSemantics
import com.rtiqa.core.design.tokens.RdsIcons

@Composable
fun OhmsLawPilotEntry(isArabic: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().testTag("ohms_law_entry")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(RdsIcons.Science, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(pilotTitle(isArabic), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (isArabic) "درس تفاعلي متاح دون إنترنت" else "Interactive lesson available offline",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(RdsIcons.Forward, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OhmsLawPilotScreen(
    isArabic: Boolean,
    initialCheckpoint: String,
    onCheckpoint: (String) -> Unit,
    onBack: () -> Unit,
    storageUnavailable: Boolean = false
) {
    var checkpoint by rememberSaveable { mutableStateOf(initialCheckpoint) }
    val progress = OhmsLawProgress.decode(checkpoint)
    fun save(next: OhmsLawProgress) {
        checkpoint = next.encode()
        onCheckpoint(checkpoint)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pilotTitle(isArabic), modifier = Modifier.rdsHeaderSemantics()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(RdsIcons.Back, contentDescription = if (isArabic) "العودة إلى المقررات" else "Back to courses")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Keep the feedback in view for the same question and start each new page at the top.
            key(progress.page, progress.questionIndex) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LessonStep(progress.page, isArabic)
                    if (storageUnavailable) {
                        PilotFeedback(
                            if (isArabic) "تعذّر حفظ التقدم على الجهاز. يمكنك متابعة الدرس."
                            else "Progress could not be saved on this device. You can keep learning."
                        )
                    }

                    when (progress.page) {
                        OhmsLawPage.PREDICT -> Predict(isArabic) { prediction ->
                            save(progress.copy(page = OhmsLawPage.VOLTAGE, prediction = prediction))
                        }
                        OhmsLawPage.VOLTAGE -> OhmsLawLab(OhmsLawTrial.VOLTAGE, isArabic) {
                            save(progress.copy(page = OhmsLawPage.RESISTANCE))
                        }
                        OhmsLawPage.RESISTANCE -> OhmsLawLab(OhmsLawTrial.RESISTANCE, isArabic) {
                            save(progress.copy(page = OhmsLawPage.EXPLAIN))
                        }
                        OhmsLawPage.EXPLAIN -> Explain(progress.prediction, isArabic) {
                            save(progress.copy(page = OhmsLawPage.CHECK))
                        }
                        OhmsLawPage.CHECK -> Check(
                            progress = progress,
                            isArabic = isArabic,
                            onSubmit = { answer ->
                                save(progress.copy(answers = progress.answers + answer, showingFeedback = true))
                            },
                            onNext = {
                                val nextPage = if (progress.answers.size == ohmsLawLesson.checkpoints.size)
                                    OhmsLawPage.RESULTS else OhmsLawPage.CHECK
                                save(progress.copy(page = nextPage, showingFeedback = false))
                            }
                        )
                        OhmsLawPage.RESULTS -> Results(
                            progress = progress,
                            isArabic = isArabic,
                            onRetry = { save(progress.copy(page = OhmsLawPage.CHECK, answers = emptyList())) },
                            onRestart = { save(OhmsLawProgress()) }
                        )
                    }
                }
            }
        }
    }
}

private fun pilotTitle(isArabic: Boolean): String = if (isArabic) "قانون أوم" else "Ohm’s law"

@Composable
private fun LessonStep(page: OhmsLawPage, isArabic: Boolean) {
    val title = when (page) {
        OhmsLawPage.PREDICT -> if (isArabic) "توقّع" else "Predict"
        OhmsLawPage.VOLTAGE, OhmsLawPage.RESISTANCE -> if (isArabic) "جرّب" else "Experiment"
        OhmsLawPage.EXPLAIN -> if (isArabic) "فسّر" else "Explain"
        OhmsLawPage.CHECK, OhmsLawPage.RESULTS -> if (isArabic) "تحقّق من فهمك" else "Check your understanding"
    }
    val step = pilotNumber(page.step, isArabic)
    val total = pilotNumber(4, isArabic)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (isArabic) "الخطوة $step من $total · $title" else "Step $step of $total · $title",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        LinearProgressIndicator(
            progress = { page.step / 4f },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}
        )
    }
}

@Composable
private fun Predict(isArabic: Boolean, onPredict: (Int) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    PilotHeading(ohmsLawPrediction.localizedQuestion(isArabic))
    Text(
        if (isArabic) "ستختبر توقّعك بقياس التيار في دائرة بسيطة." else "Test your prediction by measuring current in a simple circuit.",
        style = MaterialTheme.typography.bodyLarge
    )
    LessonChoices(ohmsLawPrediction.localizedOptions(isArabic), selected) { selected = it }
    PilotButton(if (isArabic) "افتح المختبر" else "Open the lab", enabled = selected >= 0, onClick = { onPredict(selected) })
}

@Composable
private fun Explain(prediction: Int, isArabic: Boolean, onNext: () -> Unit) {
    PilotHeading(if (isArabic) "ما الذي أظهرته القياسات؟" else "What did the measurements show?")
    val predictionText = ohmsLawPrediction.localizedOptions(isArabic)[prediction]
    PilotFeedback(
        if (isArabic) "توقّعت «$predictionText». في التجربة الأولى تضاعف التيار من ١ إلى ٢ أمبير."
        else "You predicted “$predictionText.” In the first experiment, current doubled from 1 to 2 amps."
    )
    Text(ohmsLawLesson.localizedSummary(isArabic).orEmpty(), style = MaterialTheme.typography.bodyLarge)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "I = V ÷ R",
                style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.clearAndSetSemantics {}
            )
            Text(
                if (isArabic) "شدة التيار = الجهد مقسومًا على المقاومة" else "Current equals voltage divided by resistance",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
    ohmsLawLesson.steps.forEach { step ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(step.localizedTitle(isArabic), Modifier.rdsHeaderSemantics(), style = MaterialTheme.typography.titleMedium)
            Text(step.localizedBody(isArabic), style = MaterialTheme.typography.bodyLarge)
        }
    }
    PilotButton(if (isArabic) "ابدأ التقييم" else "Start the check", onClick = onNext)
}

@Composable
private fun Check(progress: OhmsLawProgress, isArabic: Boolean, onSubmit: (Int) -> Unit, onNext: () -> Unit) {
    val index = progress.questionIndex
    val questions = ohmsLawLesson.checkpoints
    val question = questions[index]
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    val submitted = progress.answers.getOrNull(index)
    val number = pilotNumber(index + 1, isArabic)
    val total = pilotNumber(questions.size, isArabic)
    Text(if (isArabic) "السؤال $number من $total" else "Question $number of $total")
    PilotHeading(question.localizedQuestion(isArabic))
    LessonChoices(
        choices = question.localizedOptions(isArabic),
        selected = submitted ?: selected,
        enabled = submitted == null,
        onSelect = { selected = it }
    )
    if (submitted == null) {
        PilotButton(if (isArabic) "تحقّق من الإجابة" else "Check answer", enabled = selected >= 0, onClick = { onSubmit(selected) })
    } else {
        val correct = submitted == question.correctIndex
        val verdict = if (correct) {
            if (isArabic) "إجابة صحيحة." else "Correct."
        } else {
            if (isArabic) "إجابة غير صحيحة." else "Incorrect."
        }
        val hint = question.localizedHint(isArabic).takeUnless { correct }
        val explanation = question.localizedExplanation(isArabic)
        PilotFeedback(listOfNotNull(verdict, hint, explanation).joinToString(" "))
        val last = index == questions.lastIndex
        val next = if (last) {
            if (isArabic) "اعرض النتيجة" else "See result"
        } else {
            if (isArabic) "السؤال التالي" else "Next question"
        }
        PilotButton(next, onClick = onNext)
    }
}

@Composable
private fun Results(progress: OhmsLawProgress, isArabic: Boolean, onRetry: () -> Unit, onRestart: () -> Unit) {
    PilotHeading(if (isArabic) "نتيجة التقييم" else "Your result")
    val score = pilotNumber(progress.score, isArabic)
    val total = pilotNumber(ohmsLawLesson.checkpoints.size, isArabic)
    PilotFeedback(if (isArabic) "$score من $total إجابات صحيحة" else "$score of $total correct")
    ohmsLawLesson.localizedTakeaways(isArabic).forEach { takeaway ->
        Text(takeaway, style = MaterialTheme.typography.bodyLarge)
    }
    PilotButton(if (isArabic) "أعد التقييم" else "Retry the check", onClick = onRetry)
    OutlinedButton(onClick = onRestart, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(if (isArabic) "ابدأ الدرس من جديد" else "Restart the lesson")
    }
}

@Composable
private fun LessonChoices(choices: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEachIndexed { index, choice ->
            val active = index == selected
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(index) })
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("ohms_law_choice_$index"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(active, onClick = null, enabled = enabled)
                    Text(choice, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
internal fun PilotHeading(text: String) {
    Text(
        text,
        modifier = Modifier.rdsHeaderSemantics().semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.headlineSmall
    )
}

@Composable
internal fun PilotButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ohms_law_continue")
    ) {
        Text(label)
    }
}

@Composable
private fun PilotFeedback(text: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}
