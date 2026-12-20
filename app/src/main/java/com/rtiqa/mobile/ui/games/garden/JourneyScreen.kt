package com.rtiqa.mobile.ui.games.garden

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun JourneyEntry(ar: Boolean, open: () -> Unit) {
    val title = if (ar) "ابدأ رحلتك" else "Start your journey"
    Button(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("journey_start")) {
        Text("🗺️  $title")
    }
    ListenButton(if (ar) "اضغط على زر الرحلة لتبدأ، أو اختر تدريباً من الأسفل" else
        "Tap start to begin your journey or choose a practice activity below", ar)
}

@Composable
internal fun JourneyMap(ar: Boolean, done: Set<String>, finish: (Mission) -> Unit, scroll: androidx.compose.foundation.ScrollState) {
    var learnArabic by rememberSaveable { mutableStateOf(ar) }
    val chapters = remember(ar, learnArabic) { journey(learnArabic, ar) }
    var selected by rememberSaveable { mutableStateOf("") }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val chapter = chapters.find { it.id == selected }
    val mission = chapter?.missions?.getOrNull(index)
    val voice = LocalGardenVoice.current
    var narrate by rememberSaveable { mutableStateOf(false) }
    var slow by rememberSaveable { mutableStateOf(false) }
    SideEffect { voice.slowSpeech = slow }
    val welcome = if (ar) "اختر وجهتك. يمكنك العودة لإكمال الرحلة." else "Choose a destination. Come back to continue."
    val directions = welcome + " " + chapters.joinToString(". ") { it.title }
    LaunchedEffect(selected, index) { scroll.scrollTo(0) }
    DisposableEffect(selected, index) { onDispose { voice.stop() } }
    TextButton(onClick = {
        narrate = !narrate
        if (!narrate) voice.stop()
    }, modifier = Modifier.testTag("journey_narrator")) {
        Text(if (narrate) (if (ar) "🔊 إيقاف الإرشاد الصوتي" else "🔊 Turn narration off")
            else (if (ar) "🔈 تشغيل الإرشاد الصوتي" else "🔈 Turn narration on"))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = slow, onClick = { slow = !slow; voice.stop() },
            label = { Text(if (ar) "صوت بطيء" else "Slow voice") },
            modifier = Modifier.testTag("journey_slow_voice"))
        OutlinedButton(onClick = { voice.stop() }, enabled = voice.speaking,
            modifier = Modifier.testTag("journey_stop_voice")) {
            Text(if (ar) "إيقاف الصوت" else "Stop audio")
        }
    }
    if (chapter == null || mission == null) {
        Text(if (ar) "اختر لغة التعلّم" else "Choose a learning language")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = learnArabic, onClick = { learnArabic = true },
                label = { Text("العربية") }, modifier = Modifier.testTag("journey_language_ar"))
            FilterChip(selected = !learnArabic, onClick = { learnArabic = false },
                label = { Text("English") }, modifier = Modifier.testTag("journey_language_en"))
        }
        LaunchedEffect(narrate, learnArabic) { if (narrate) voice.read(directions, ar) }
        val totalMissions = chapters.sumOf { it.missions.size }
        val finishedMissions = chapters.sumOf { route -> route.missions.count { it.id in done } }
        LearningTown(chapters, done)
        Text(if (ar) "مدينتك تنمو مع تعلّمك: ${finishedMissions.digits(ar)} / ${totalMissions.digits(ar)} مهمة"
            else "Your town grows as you learn: $finishedMissions / $totalMissions missions")
        val recommended = chapters.firstOrNull { route -> route.missions.any { it.id !in done } }
        if (recommended != null) {
            Button(onClick = { index = recommended.resume(done); selected = recommended.id },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("journey_resume")) {
                Text((if (ar) "واصل التعلّم: " else "Continue learning: ") + recommended.title)
            }
        }
        Text(welcome)
        ListenButton(directions, ar)
        chapters.forEach { route ->
            val total = route.missions.size
            val count = route.missions.count { it.id in done }
            ElevatedCard(onClick = {
                index = route.resume(done)
                selected = route.id
            }, modifier = Modifier.fillMaxWidth().testTag("journey_${route.id}")) {
                Column(Modifier.padding(16.dp)) {
                    Text(route.icon + "  " + route.title, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { count.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    Text(if (count == total) (if (ar) "✓ إعادة الرحلة" else "✓ Play again")
                        else "${count.digits(ar)} / ${total.digits(ar)}")
                }
            }
        }
        return
    }
    TextButton(onClick = { selected = "" }, modifier = Modifier.testTag("journey_map")) {
        Text("🗺️  " + chapter.title + "   " + (index + 1).digits(ar) + " / " + chapter.missions.size.digits(ar))
    }
    key(mission.id) {
        MissionPanel(mission, ar, learnArabic, narrate, finish, index == chapter.missions.lastIndex) {
            if (index == chapter.missions.lastIndex) selected = "" else index++
        }
    }
}

@Composable
private fun MissionPanel(m: Mission, ar: Boolean, learnArabic: Boolean, narrate: Boolean, finish: (Mission) -> Unit, last: Boolean, next: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var misses by rememberSaveable { mutableIntStateOf(0) }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    var usedHelp by rememberSaveable { mutableStateOf(false) }
    var hint by rememberSaveable { mutableStateOf(false) }
    var written by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    var heard by rememberSaveable { mutableStateOf(false) }
    val canChoose = m.kind != Challenge.LISTEN || heard || usedHelp
    val markHeard: () -> Unit = { if (m.kind == Challenge.LISTEN) heard = true }
    val solved = step == m.parts.size
    val prompt = when (m.kind) {
        Challenge.FIND -> if (ar) "ابحث عن مفتاح الباب. اختر الحرف." else "Find the key. Choose the letter."
        Challenge.TRACE -> if (ar) "تتبّع الحرف بإصبعك" else "Trace the letter with your finger"
        Challenge.SPELL -> if (ar) "ركّب الكلمة حرفًا حرفًا" else "Build the word letter by letter"
        Challenge.READ -> if (ar) "اقرأ واختر ما يطابق الصورة" else "Read and match the picture"
        Challenge.SENTENCE -> if (ar) "رتّب كلمات الرسالة" else "Put the message in order"
        Challenge.WRITE -> if (ar) "استمع واكتب ما تسمع" else "Listen and type what you hear"
        Challenge.COUNT -> if (ar) "اجمع الثمار في السلة ثم اختر العدد" else "Collect the fruit, then choose the number"
        Challenge.CALCULATE, Challenge.PATTERN -> m.speech
        Challenge.LISTEN -> if (ar) "استمع ثم اختر الصورة التي سمعت اسمها" else "Listen, then choose the picture you heard"
        Challenge.SIGN -> m.directions
    }
    val complete: () -> Unit = {
        if (step < m.parts.size) {
            step++
            misses = 0
            hint = false
            if (step == m.parts.size && !usedHelp) finish(m)
        }
    }
    val wrong: () -> Unit = {
        misses++
        if (misses >= 2) {
            hint = true
            usedHelp = true
        }
    }

    val voice = LocalGardenVoice.current
    val feedback = when {
        solved && usedHelp -> if (ar) "جرّب مرة أخرى دون تلميح" else "Try again without a hint"
        solved -> if (ar) "أحسنت، تابع الرحلة" else "Well done, continue your journey"
        hint -> if (ar) "انظر إلى التلميح" else "Look at the hint"
        misses > 0 -> if (ar) "حاول مرة أخرى" else "Try again"
        else -> prompt
    }
    LaunchedEffect(narrate, solved, misses, hint, attempt) {
        if (narrate) {
            if (!solved && !hint && misses == 0 && m.kind in listOf(
                    Challenge.FIND, Challenge.TRACE, Challenge.SPELL, Challenge.SENTENCE, Challenge.WRITE, Challenge.LISTEN)) {
                voice.readSeries(listOf(SpeechPart(prompt, ar), SpeechPart(m.speech, learnArabic, slow = true)), markHeard)
            } else voice.read(feedback, ar)
        }
    }
    val crossing = m.kind == Challenge.SPELL || m.kind == Challenge.SENTENCE
    if (crossing) {
        val tiles = remember(m.id, step, attempt) { if (solved) emptyList() else m.choices(step, attempt) }
        Crossing(m, step, tiles, ar) { option ->
            if (step < m.parts.size && option == m.parts[step]) complete() else wrong()
        }
    } else if (m.kind == Challenge.PATTERN) PatternBoard(m, step)
    else JourneyGate(m, solved)
    Text(if (solved) m.answer else prompt, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    // Instructions use the interface language. The letter/word model uses the chosen learning language.
    key(solved, prompt) {
        ListenButton(feedback, ar, label = if (ar) "استمع إلى الإرشاد" else "Listen to instructions")
    }
    if (m.kind !in listOf(Challenge.CALCULATE, Challenge.COUNT, Challenge.PATTERN) &&
        (m.kind !in listOf(Challenge.READ, Challenge.SIGN) || solved || hint)) {
        key(solved, m.speech) {
            ListenButton(m.speech, learnArabic, tag = "journey_example",
                label = if (ar) "استمع إلى المثال" else "Listen to the example", onFinished = markHeard)
            ListenButton(m.speech, learnArabic, tag = "journey_example_slow",
                label = if (ar) "استمع ببطء" else "Listen slowly", slow = true, onFinished = markHeard)
        }
    }
    if (solved) {
        if (usedHelp) {
            Text(if (ar) "أنهيت التدريب بمساعدة. جرّب وحدك لتسجيل الإنجاز." else "Practice complete. Try without a hint to record progress.")
            Button(onClick = {
                step = 0
                attempt++
                written = ""
                picked = 0
                heard = false
                usedHelp = false
            }, modifier = Modifier.testTag("journey_retry")) {
                Text(if (ar) "أحاول وحدي" else "Try on my own")
            }
        } else {
            Text(if (ar) "أحسنت، فتحت الطريق!" else "Well done! Path unlocked.")
        }
        Button(onClick = next, modifier = Modifier.fillMaxWidth().testTag("journey_next")) {
            Text(if (last) (if (ar) "العودة للخريطة" else "Return to map") else (if (ar) "تابع" else "Continue"))
        }
        return
    }
    if (m.kind == Challenge.TRACE) {
        TraceLetter(m.answer, ar, complete)
    } else if (m.kind == Challenge.WRITE) {
        if (voice.unavailable && !hint) {
            Button(onClick = { hint = true; usedHelp = true }) {
                Text(if (ar) "عرض النص للتدريب" else "Show text for copy practice")
            }
        }
        OutlinedTextField(value = written, onValueChange = { written = it.take(128) },
            label = { Text(if (ar) "اكتب هنا" else "Write here") },
            modifier = Modifier.fillMaxWidth().testTag("journey_write"))
        Button(onClick = { if (m.acceptsWriting(written)) complete() else wrong() },
            enabled = written.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("journey_check_write")) {
            Text(if (ar) "تحقّق" else "Check")
        }
    } else {
        if (m.clue.isNotEmpty() && (attempt == 0 || m.kind == Challenge.CALCULATE || m.kind == Challenge.FIND)) Text(m.clue, fontSize = 26.sp, lineHeight = 36.sp, textAlign = TextAlign.Center)
        if (m.kind == Challenge.COUNT || m.kind == Challenge.CALCULATE) {
            val required = if (m.kind == Challenge.COUNT) checkNotNull(m.quantity) else checkNotNull(m.addend)
            FruitMission(m, ar, picked, { if (picked < required) picked++ })
            if (picked < required) {
                SkipMission(ar, next)
                return
            }
        }
        if (m.kind == Challenge.LISTEN && !hint) {
            TextButton(onClick = { hint = true; usedHelp = true }, modifier = Modifier.testTag("journey_visual_practice")) {
                Text(if (ar) "التدريب بالصورة والنص" else "Practice with picture and text")
            }
        }
        if (m.parts.size > 1 && m.kind != Challenge.PATTERN) {
            val join = if (m.kind == Challenge.SENTENCE) " " else ""
            Text(m.parts.take(step).joinToString(join) + " …", style = MaterialTheme.typography.headlineSmall)
        }
        val options = remember(m.id, step, attempt) { if (crossing) emptyList() else m.choices(step, attempt) }
        if (!crossing) options.forEach { option ->
            OutlinedButton(onClick = {
                if (canChoose && step < m.parts.size) {
                    if (option == m.parts[step]) complete() else wrong()
                }
            }, enabled = canChoose,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("choice_$option")) {
                Text(if (option == " ") (if (ar) "مسافة" else "Space") else option, fontSize = 22.sp)
            }
        }
    }
    if (misses > 0) Text(if (ar) "جرّب مرة أخرى" else "Try again")
    if (hint && m.kind != Challenge.TRACE) {
        val item = m.parts[step].let { if (it == " ") (if (ar) "مسافة" else "Space") else it }
        Text((if (ar) "جرّب: " else "Try: ") + item +
            if (m.kind == Challenge.LISTEN) " — ${m.speech}" else "")
    } else if (m.kind != Challenge.TRACE) {
        TextButton(onClick = { hint = true; usedHelp = true }) { Text(if (ar) "تلميح" else "Hint") }
    }
    SkipMission(ar, next)
}

@Composable
private fun SkipMission(ar: Boolean, next: () -> Unit) {
    TextButton(onClick = next, modifier = Modifier.testTag("journey_skip")) {
        Text(if (ar) "تخطَّ دون احتساب" else "Skip without credit")
    }
}

@Composable
private fun FruitMission(m: Mission, ar: Boolean, picked: Int, collect: () -> Unit) {
    val quantity = checkNotNull(m.quantity)
    val count = when {
        m.kind == Challenge.COUNT -> picked
        m.addition -> quantity + picked
        else -> quantity - picked
    }
    val remaining = if (m.kind == Challenge.COUNT) quantity - picked else checkNotNull(m.addend) - picked
    Text(if (ar) "السلة" else "Basket", style = MaterialTheme.typography.titleMedium)
    Text(List(count) { m.picture }.chunked(5).joinToString("\n") { it.joinToString(" ") }
        .ifEmpty { if (ar) "السلة فارغة" else "Empty basket" }, fontSize = 23.sp, textAlign = TextAlign.Center)
    if (remaining > 0) {
        val action = if (m.kind == Challenge.COUNT || m.addition) {
            if (ar) "ضع ثمرة في السلة" else "Put one fruit in the basket"
        } else if (ar) "أخرج ثمرة من السلة" else "Take one fruit out"
        Button(onClick = collect, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("journey_collect")) {
            Text("${m.picture}  $action")
        }
        Text(List(remaining) { m.picture }.chunked(5).joinToString("\n") { it.joinToString(" ") },
            fontSize = 20.sp, textAlign = TextAlign.Center)
    }
}
