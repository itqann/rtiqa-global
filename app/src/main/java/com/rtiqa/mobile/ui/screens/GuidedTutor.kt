package com.rtiqa.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.core.ai.GuidedRound
import com.rtiqa.core.ai.StudyPath
import com.rtiqa.mobile.ui.games.garden.GardenEntry
import com.rtiqa.mobile.ui.games.garden.Track
import com.rtiqa.mobile.ui.games.garden.digits
import com.rtiqa.mobile.ui.games.garden.lessons
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.GuidedSession

private fun StudyPath.title(ar: Boolean) = when (this) {
    StudyPath.COUNT -> if (ar) "نعدّ التفاح" else "Count the apples"
    StudyPath.STORY -> if (ar) "قصة وسؤال" else "Story time"
    StudyPath.FRACTIONS -> if (ar) "الابتدائي · القسمة بالتساوي" else "Primary · Equal shares"
    StudyPath.MOTION -> if (ar) "الثانوي · الحركة والسرعة" else "Secondary · Motion and speed"
    StudyPath.DATA -> if (ar) "الجامعة · تحليل البيانات" else "University · Data analysis"
    StudyPath.TEACHING -> if (ar) "للمعلّم · أنشطة صفية" else "Teaching · Classroom activities"
    StudyPath.SELF_STUDY -> if (ar) "التعلّم الذاتي" else "Independent study"
}

private fun StudyPath.icon(): ImageVector = when (this) {
    StudyPath.COUNT -> Icons.Default.TouchApp
    StudyPath.STORY -> Icons.AutoMirrored.Filled.MenuBook
    StudyPath.FRACTIONS -> Icons.Default.PieChart
    StudyPath.MOTION -> Icons.AutoMirrored.Filled.DirectionsBike
    StudyPath.DATA -> Icons.Default.BarChart
    StudyPath.TEACHING -> Icons.Default.School
    StudyPath.SELF_STUDY -> Icons.Default.Lightbulb
}

@Composable
internal fun GuidedEntry(ar: Boolean, enabled: Boolean, start: () -> Unit, paths: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Surface(onClick = start, enabled = enabled, color = Color.Transparent, contentColor = LocalContentColor.current,
            modifier = Modifier.fillMaxWidth().testTag("tutor_count")) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Apple(Modifier.size(56.dp))
                Column(Modifier.weight(1f)) {
                    Text(StudyPath.COUNT.title(ar), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(if (ar) "المس واسمع وتعلّم" else "Tap, listen and learn", style = MaterialTheme.typography.bodyMedium)
                }
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null)
            }
        }
        FilledTonalButton(onClick = paths, enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).testTag("tutor_paths")) {
            Text(if (ar) "الحروف والقصص وكل المسارات" else "Letters, stories and all paths", Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
internal fun StudyPaths(ar: Boolean, back: () -> Unit, choose: (StudyPath) -> Unit, garden: (() -> Unit)?) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, if (ar) "عودة" else "Back") }
            Text(if (ar) "اختر ما تريد أن تتعلّمه" else "Choose what to learn",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (garden != null) GardenEntry(ar, garden)
            StudyPath.entries.forEach { path ->
                ElevatedCard(onClick = { choose(path) }, modifier = Modifier.fillMaxWidth().testTag("path_${path.name}")) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(path.icon(), null, tint = MaterialTheme.colorScheme.primary)
                        Text(path.title(ar), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GuidedTutor(game: GuidedSession, guest: Boolean, vm: AiTutorViewModel) {
    val ar = game.ar
    fun lang(a: String, e: String) = if (ar) a else e
    val round = game.round
    val task = round.task
    val colors = MaterialTheme.colorScheme
    val feedback = round.feedback(ar)
    var muted by rememberSaveable { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var noVoice by remember(ar) { mutableStateOf(false) }
    val reader = rememberTutorReader(ar, interrupt = true) { noVoice = true }
    val intro = if (task.total > 0) task.prompt + lang(" المس التفاحات ثم اختر العدد.", " Tap the apples, then choose a number.")
        else task.prompt + " " + task.choices.joinToString(lang("، ", ", "))
    val spoken = when {
        round.solved || round.misses.size >= 2 -> feedback
        round.counted.isNotEmpty() -> {
            val number = Track.NUMBERS.lessons[round.counted.size]
            if (ar) number.arabicWord else number.word
        }
        feedback.isNotBlank() -> feedback
        else -> intro
    }
    LaunchedEffect(game.path, task, spoken, muted) {
        if (!muted) reader(spoken) else reader("")
    }
    BackHandler(onBack = vm::exitGuided)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::exitGuided, modifier = Modifier.testTag("guided_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, lang("العودة للمعلم", "Back to tutor"))
            }
            Text(game.path.title(ar), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = {
                noVoice = false
                if (muted) muted = false else reader(if (round.solved) feedback else intro + " " + feedback)
            }, modifier = Modifier.testTag("guided_replay")) {
                Icon(Icons.Default.Replay, lang("أعد القراءة", "Read again"))
            }
            IconButton(onClick = { muted = !muted }, modifier = Modifier.testTag("guided_sound")) {
                Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    if (muted) lang("تشغيل الصوت", "Unmute") else lang("كتم الصوت", "Mute"))
            }
        }
        val scroll = rememberScrollState()
        LaunchedEffect(task) { scroll.scrollTo(0) }
        LaunchedEffect(round.solved) { if (round.solved) scroll.animateScrollTo(scroll.maxValue) }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(scroll).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val count = game.progress.completed.digits(ar)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Star, null, tint = colors.tertiary)
                Text(lang("أنجزت $count", "Completed $count"), style = MaterialTheme.typography.labelLarge)
                val level = (game.progress.tier + 1).digits(ar)
                if (game.path in setOf(StudyPath.COUNT, StudyPath.FRACTIONS, StudyPath.MOTION, StudyPath.DATA)) {
                    Text(lang("· المستوى $level", "· Level $level"), style = MaterialTheme.typography.labelLarge)
                }
            }
            Surface(color = colors.primaryContainer, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Text(task.prompt, Modifier.padding(16.dp).testTag("guided_question"), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
            if (task.total > 0) {
                if (!round.solved) Text(lang("المس كل تفاحة مرّة ثم اختر العدد", "Tap each apple once, then choose the number"),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                AppleGroup(0, task.left, round, ar, vm::tap)
                if (!round.solved) Text("+", fontWeight = FontWeight.Bold, color = colors.primary, fontSize = 24.sp)
                AppleGroup(task.left, task.right, round, ar, vm::tap)
                if (!round.solved) {
                    val seen = round.counted.size.digits(ar)
                    Text(lang("عددتُ $seen", "I counted $seen"), Modifier.testTag("guided_count"),
                        style = MaterialTheme.typography.titleMedium, color = colors.primary)
                }
            }
            if (game.path == StudyPath.MOTION && task.motion != null && !round.solved) {
                MotionLab(checkNotNull(task.motion), ar)
            }
            if (feedback.isNotBlank()) Surface(color = if (round.solved) colors.tertiaryContainer else colors.secondaryContainer,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("guided_feedback")) {
                Text(feedback, Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge)
            }
            if (round.solved) {
                Button(onClick = vm::nextGuided, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("guided_next")) {
                    Text(lang("السؤال التالي", "Next question"), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            } else {
                val numeric = task.choices.all { choice -> choice.all { it.isDigit() } }
                if (numeric) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        task.choices.forEachIndexed { i, choice ->
                            Button({ vm.choose(i) }, Modifier.weight(1f).heightIn(min = 58.dp).testTag("guided_option_$i"),
                                enabled = i !in round.misses, contentPadding = PaddingValues(4.dp),
                                shape = RoundedCornerShape(16.dp)) {
                                Text(choice, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else task.choices.forEachIndexed { i, choice ->
                    OutlinedButton(onClick = { vm.choose(i) }, enabled = i !in round.misses,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("guided_option_$i")) {
                        Text(choice, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    }
                }
                if (!round.helped) TextButton(onClick = vm::help, modifier = Modifier.testTag("guided_hint")) {
                    Icon(Icons.Default.Lightbulb, null)
                    Text(lang("أحتاج تلميحًا", "Give me a hint"))
                }
            }
            if (noVoice) Text(lang("الصوت المحلي غير متاح. يمكنك المتابعة بالصور والنص.", "Offline voice unavailable. Continue with pictures and text."),
                style = MaterialTheme.typography.bodySmall)
            Text(when {
                game.unsaved -> lang("تعذّر حفظ التقدّم. يمكنك متابعة النشاط.", "Progress could not be saved. You can keep practising.")
                guest -> lang("هذا التقدّم مشترك بين ضيوف الجهاز.", "Guests on this device share this progress.")
                else -> lang("يُحفظ التقدّم على الجهاز حتى الخروج من الحساب أو تغيير المدرسة.", "Saved on this device until sign-out or a change of school.")
            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            TextButton(onClick = { reset = true }) { Text(lang("البدء من جديد", "Start over")) }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false },
        title = { Text(lang("مسح تقدّم هذا المسار بهذه اللغة؟", "Reset this path in this language?")) },
        confirmButton = { TextButton(onClick = { reset = false; vm.restartGuided() }) { Text(lang("مسح", "Reset")) } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text(lang("إلغاء", "Cancel")) } })
}

/** A ruler compares the target journey with a speed chosen by the learner. */
@Composable
private fun MotionLab(journey: com.rtiqa.core.ai.Journey, ar: Boolean) {
    var speed by remember(journey) { mutableIntStateOf(1) }
    val actual = speed * journey.seconds
    val distance = journey.metres
    val current = actual.digits(ar)
    val target = distance.digits(ar)
    val colors = MaterialTheme.colorScheme
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (ar) "جرّب سرعة ${speed.digits(true)} م/ث" else "Try ${speed} m/s",
            style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 12.dp)) {
            val max = 14 * journey.seconds
            fun x(metres: Int): Float {
                val fraction = metres.toFloat() / max
                return size.width * (if (rtl) 1f - fraction else fraction)
            }
            val y = size.height / 2
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 5.dp.toPx(), StrokeCap.Round)
            drawLine(colors.primary, Offset(x(0), y), Offset(x(actual), y), 5.dp.toPx(), StrokeCap.Round)
            drawCircle(colors.tertiary, 10.dp.toPx(), Offset(x(distance), y), style = Stroke(3.dp.toPx()))
            drawCircle(colors.primary, 6.dp.toPx(), Offset(x(actual), y))
        }
        Text(if (ar) "المسافة $current م · الهدف $target م" else "Distance $current m · Target $target m",
            style = MaterialTheme.typography.bodyMedium)
        Slider(value = speed.toFloat(), onValueChange = { speed = it.toInt().coerceIn(1, 14) },
            valueRange = 1f..14f, steps = 12, modifier = Modifier.testTag("guided_speed").semantics {
                contentDescription = if (ar) "السرعة بالمتر في الثانية" else "Speed in metres per second"
            })
    }
}

@Composable
private fun AppleGroup(start: Int, size: Int, round: GuidedRound, ar: Boolean, tap: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / 54).toInt().coerceIn(1, 5)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (start until start + size).chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    group.forEach { index ->
                        val order = round.counted.indexOf(index) + 1
                        val picked = order > 0
                        val label = if (ar) "تفاحة ${(index + 1).digits(true)}" else "Apple ${index + 1}"
                        val state = if (picked) (if (ar) "عُدّت" else "Counted") else (if (ar) "لم تُعدّ" else "Not counted")
                        Surface(onClick = { tap(index) }, enabled = !picked && !round.solved,
                            shape = RoundedCornerShape(14.dp),
                            border = if (!picked && round.helped) BorderStroke(2.dp, colors.primary) else null,
                            color = if (picked) colors.tertiaryContainer else colors.surfaceContainerHigh,
                            modifier = Modifier.size(49.dp).testTag("guided_apple_$index").semantics {
                                contentDescription = label
                                stateDescription = state
                            }) {
                            Box(contentAlignment = Alignment.Center) {
                                Apple(Modifier.size(40.dp))
                                if (picked) Text(order.digits(ar), color = Color.White, fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Apple(modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 100f, size.height / 100f, Offset.Zero) {
            drawLine(Color(0xFF754125), Offset(50f, 33f), Offset(43f, 9f), 6f, StrokeCap.Round)
            drawPath(Path().apply {
                moveTo(50f, 23f)
                cubicTo(51f, 8f, 65f, 4f, 80f, 6f)
                cubicTo(75f, 21f, 65f, 25f, 50f, 23f)
            }, Color(0xFF258055))
            drawPath(Path().apply {
                moveTo(50f, 31f)
                cubicTo(8f, 9f, -2f, 65f, 28f, 91f)
                cubicTo(36f, 98f, 44f, 89f, 50f, 92f)
                cubicTo(64f, 96f, 71f, 96f, 82f, 78f)
                cubicTo(104f, 39f, 77f, 14f, 50f, 31f)
            }, Color(0xFFBD2243))
            drawOval(Color(0xFFFF9A98), Offset(21f, 36f), Size(9f, 16f))
        }
    }
}
