package com.rtiqa.mobile.ui.games.garden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SpatialEntry(ar: Boolean, open: () -> Unit) {
    ElevatedCard(onClick = open, modifier = Modifier.fillMaxWidth().testTag("garden_3d")) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("🏝️", fontSize = 37.sp)
            Column(Modifier.weight(1f)) {
                Text(if (ar) "عالم المغامرات ثلاثية الأبعاد" else "3D adventure world",
                    style = MaterialTheme.typography.titleMedium)
                Text(if (ar) "استكشف، اجمع، ابنِ وتعلّم دون إنترنت" else "Explore, collect, build and learn offline")
            }
        }
    }
}

@Composable
internal fun SpatialAdventure(ar: Boolean, learned: Set<String>, finished: (SpatialWorld) -> Unit, scroll: ScrollState) {
    var languageAr by rememberSaveable { mutableStateOf(ar) }
    var kindName by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableIntStateOf(1) }
    val kind = WorldKind.entries.firstOrNull { it.name == kindName }
    val level = kind?.let { WorldLevel(it, number.coerceIn(1, 3), languageAr) }
    LaunchedEffect(kindName, number) { scroll.scrollTo(0) }
    BackHandler(enabled = level != null) { kindName = "" }
    if (level != null) {
        TextButton(onClick = { kindName = "" }, modifier = Modifier.testTag("world_map")) {
            Text(if (ar) "العودة إلى المغامرات" else "Back to adventures")
        }
        key(level.id) {
            SpatialPanel(level, ar, finished) {
                if (number < 3) number++ else kindName = ""
            }
        }
        return
    }
    Text(if (ar) "اختر مغامرتك" else "Choose your adventure", style = MaterialTheme.typography.headlineSmall)
    ListenButton(if (ar) "اختر الجسر، أو القرية، أو جزيرة الكلمات. استخدم الأسهم للتحرك وزر التفاعل عند الوصول."
        else "Choose a bridge, village or word island. Use the arrows to move and interact when you arrive.", ar)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = languageAr, onClick = { languageAr = true },
            label = { Text("العربية") }, modifier = Modifier.testTag("world_language_ar"))
        FilterChip(selected = !languageAr, onClick = { languageAr = false },
            label = { Text("English") }, modifier = Modifier.testTag("world_language_en"))
    }
    WorldKind.entries.forEach { choice ->
        val levels = (1..3).map { WorldLevel(choice, it, languageAr) }
        val complete = levels.count { it.id in learned }
        val first = levels.first()
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text((when (choice) {
                    WorldKind.BRIDGE -> "🌉"
                    WorldKind.FARM -> "🌾"
                    WorldKind.ISLAND -> "🏝️"
                }) + "  " + first.title(ar), style = MaterialTheme.typography.titleLarge)
                Text(first.description(ar))
                LinearProgressIndicator(progress = { complete / 3f }, modifier = Modifier.fillMaxWidth())
                Text(if (ar) "${complete.digits(ar)} من ٣ مراحل" else "$complete of 3 stages")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    levels.forEach { stage ->
                        OutlinedButton(onClick = { number = stage.level; kindName = choice.name },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .testTag("world_${choice.name}_${stage.level}")) {
                            Text((if (stage.id in learned) "✓ " else "") + stage.level.digits(ar))
                        }
                    }
                }
            }
        }
    }
}

private fun SpatialWorld.objective(ar: Boolean): String {
    val n = level.required.digits(ar)
    return when (level.kind) {
        WorldKind.BRIDGE -> if (ar) "ابنِ جسرًا بطول $n وحدات. اختر ألواحًا من المخازن ثم ضعها عند بداية النهر."
            else "Build a bridge $n units long. Pick beams from the stores and place them at the riverbank."
        WorldKind.FARM -> {
            val crop = if (level.crop == 0) (if (ar) "تفاح 🍎" else "apples 🍎") else (if (ar) "جزر 🥕" else "carrots 🥕")
            if (ar) "اجمع $n من $crop وسلّمها إلى السوق." else "Collect $n $crop and deliver them to the market."
        }
        WorldKind.ISLAND -> if (ar) "اجمع حروف الكلمة «${level.word}» بالترتيب، ثم توجّه إلى البوابة."
            else "Collect the letters of ${level.word} in order, then reach the gate."
    }
}

private fun SpatialWorld.action(ar: Boolean): String = when {
    player == level.goal -> when (level.kind) {
        WorldKind.FARM -> if (ar) "سلّم الطلب" else "Deliver order"
        WorldKind.ISLAND -> if (ar) "افتح البوابة" else "Open gate"
        WorldKind.BRIDGE -> if (ar) "أكمل الرحلة" else "Finish expedition"
    }
    level.kind == WorldKind.BRIDGE && atObject >= 0 -> {
        val units = objects[atObject].value.digits(ar)
        if (ar) "خذ لوحًا بطول $units" else "Take a $units-unit beam"
    }
    level.kind == WorldKind.BRIDGE && player == WorldCell(0, 2) ->
        if (ar) "ضع اللوح على الجسر" else "Place beam"
    atObject >= 0 && !isTaken(atObject) -> {
        val label = objects[atObject].label
        if (ar) "اجمع $label" else "Collect $label"
    }
    else -> if (ar) "تفاعل" else "Interact"
}

private fun SpatialWorld.feedback(ar: Boolean): String = when (event) {
    WorldEvent.START -> if (ar) "تحرّك بالأسهم. ابحث عن الأدوات أو العناصر." else "Move with the arrows. Find the objects."
    WorldEvent.WALK -> if (atObject >= 0 || player == level.goal ||
        (level.kind == WorldKind.BRIDGE && player == WorldCell(0, 2))) action(ar)
        else if (ar) "استكشف الطريق" else "Explore the path"
    WorldEvent.BLOCKED -> if (ar) "الطريق مغلق هنا. جرّب اتجاهًا آخر." else "That way is blocked. Try another direction."
    WorldEvent.PICKED -> if (ar) "معك لوح بطول ${cargo.digits(ar)}. توجّه إلى بداية النهر." else "You have a $cargo-unit beam. Head to the riverbank."
    WorldEvent.BUILT -> if (built == level.required) {
        if (ar) "اكتمل الجسر! اعبر إلى المكان المقابل." else "Bridge complete! Cross to the destination."
    } else if (ar) "بنيت ${built.digits(ar)} وحدات. اجمع المزيد." else "Built $built units. Collect more."
    WorldEvent.TOO_LONG -> if (ar) "اللوح أطول من المسافة المتبقية. اختر لوحًا أقصر." else "This beam is longer than the gap. Choose a shorter beam."
    WorldEvent.NEED_CARGO -> if (ar) "ارجع إلى أحد المخازن لاختيار لوح." else "Return to a store to pick a beam."
    WorldEvent.HARVEST -> if (count == level.required) {
        if (ar) "الطلب جاهز! توجّه إلى السوق." else "Order ready! Head to market."
    } else if (ar) "جمعت ${count.digits(ar)}. تابع الحصاد." else "Collected $count. Keep harvesting."
    WorldEvent.WRONG_CROP -> if (ar) "هذا ليس المحصول المطلوب. جرّب محصولًا آخر." else "That is not the requested crop. Try another."
    WorldEvent.BASKET_FULL -> if (ar) "السلة تحمل العدد المطلوب. توجّه إلى السوق." else "You have the exact order. Head to market."
    WorldEvent.NEED_MORE -> if (ar) "أكمل المهمة أولًا." else "Complete the task first."
    WorldEvent.LETTER -> if (count == level.word.length) {
        if (ar) "اكتملت الكلمة! توجّه إلى البوابة." else "Word complete! Head to the gate."
    } else if (ar) "أحسنت. ابحث عن الحرف التالي." else "Well done. Find the next letter."
    WorldEvent.WRONG_LETTER -> if (ar) "راجع ترتيب الحروف وجرّب مرة أخرى." else "Check the letter order and try again."
    WorldEvent.NOTHING -> if (ar) "اقترب من عنصر أو وجهة أولًا." else "Move to an object or destination first."
    WorldEvent.COMPLETE -> if (ar) "أحسنت! أنجزت المغامرة." else "Well done! Adventure complete."
}

@Composable
private fun SpatialPanel(level: WorldLevel, ar: Boolean, finished: (SpatialWorld) -> Unit, next: () -> Unit) {
    val saver = remember(level) { Saver<SpatialWorld, IntArray>(save = { it.snapshot() },
        restore = { SpatialWorld.restore(level, it) }) }
    var world by rememberSaveable(level.id, stateSaver = saver) { mutableStateOf(SpatialWorld(level)) }
    var narrate by rememberSaveable { mutableStateOf(false) }
    val voice = LocalGardenVoice.current
    val feedback = world.feedback(ar)
    val objective = world.objective(ar)
    DisposableEffect(voice) { onDispose { voice.stop() } }
    LaunchedEffect(narrate, feedback) {
        if (narrate && (world.event != WorldEvent.WALK || world.atObject >= 0 || world.player == level.goal ||
            (level.kind == WorldKind.BRIDGE && world.player == WorldCell(0, 2)))) {
            if (world.event == WorldEvent.START) {
                voice.readSeries(listOf(SpeechPart(objective, ar)) +
                    if (level.kind == WorldKind.ISLAND) listOf(SpeechPart(level.word, level.arabic, true)) else emptyList())
            } else voice.read(feedback, ar)
        }
    }
    Text(level.title(ar) + " · " + level.level.digits(ar), style = MaterialTheme.typography.titleLarge)
    Text(objective, textAlign = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = narrate, onClick = { narrate = !narrate; if (!narrate) voice.stop() },
            label = { Text(if (ar) "إرشاد صوتي" else "Voice guide") })
        ListenButton(objective, ar, tag = "world_listen", label = if (ar) "استمع" else "Listen")
    }
    if (level.kind == WorldKind.ISLAND) {
        ListenButton(level.word, level.arabic, tag = "world_word_audio",
            label = if (ar) "استمع إلى الكلمة" else "Listen to the word", slow = true)
    }
    if (voice.unavailable) {
        Text(if (ar) "الصوت المحلي غير متوفر. يمكنك متابعة المغامرة بالصور والأرقام."
            else "Offline voice is unavailable. Continue using pictures and numbers.",
            style = MaterialTheme.typography.bodySmall)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        SpatialRenderer(world, ar)
        val progress = when (level.kind) {
            WorldKind.BRIDGE -> "${world.built.digits(ar)} / ${level.required.digits(ar)}  ·  🪵 ${world.cargo.digits(ar)}"
            WorldKind.FARM -> "${if (level.crop == 0) "🍎" else "🥕"}  ${world.count.digits(ar)} / ${level.required.digits(ar)}"
            WorldKind.ISLAND -> level.word.take(world.count) + " " + "□".repeat(level.word.length - world.count)
        }
        Text(progress, modifier = Modifier.testTag("world_progress"), style = MaterialTheme.typography.headlineSmall)
        Text(feedback, modifier = Modifier.testTag("world_feedback"), textAlign = TextAlign.Center)
        if (world.complete) {
            Button(onClick = next, modifier = Modifier.fillMaxWidth().testTag("world_next")) {
                Text(if (ar) "تابع المغامرة" else "Continue adventure")
            }
        } else {
            // Physical directions retain their positions in RTL. Large controls also work with TalkBack.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("←", -1, 0), Triple("↑", 0, 1), Triple("↓", 0, -1), Triple("→", 1, 0)).forEach { (arrow, dx, dz) ->
                        val tag = when (arrow) { "←" -> "left"; "↑" -> "forward"; "↓" -> "back"; else -> "right" }
                        val direction = when (tag) {
                            "left" -> if (ar) "يسار" else "Left"
                            "right" -> if (ar) "يمين" else "Right"
                            "forward" -> if (ar) "إلى الأمام" else "Forward"
                            else -> if (ar) "إلى الخلف" else "Back"
                        }
                        OutlinedButton(onClick = { world = world.move(dx, dz) },
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("world_$tag")
                                .semantics { contentDescription = direction }, contentPadding = PaddingValues(0.dp)) {
                            Text(arrow, fontSize = 25.sp)
                        }
                    }
                }
            }
            Button(onClick = {
                val before = world
                world = before.interact()
                if (!before.complete && world.complete) finished(world)
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 55.dp).testTag("world_interact")) {
                Text(world.action(ar))
            }
        }
    }
    if (!world.complete) {
        TextButton(onClick = { voice.read(feedback, ar) }, modifier = Modifier.testTag("world_feedback_audio")) {
            Text(if (ar) "🔊 استمع إلى الخطوة التالية" else "🔊 Hear the next step")
        }
        TextButton(onClick = { voice.stop(); world = SpatialWorld(level) }, modifier = Modifier.testTag("world_restart")) {
            Text(if (ar) "إعادة المحاولة" else "Restart stage")
        }
    }
}
