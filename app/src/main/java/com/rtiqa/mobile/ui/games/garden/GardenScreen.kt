package com.rtiqa.mobile.ui.games.garden

import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.mobile.R
import java.util.Locale

// Rtiqa's in-app language can differ from the device locale and from the alphabet being learned.
@Composable
private fun gardenResources(isArabic: Boolean): Resources {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, isArabic) {
        context.createConfigurationContext(Configuration(configuration).apply {
            setLocale(if (isArabic) Locale.forLanguageTag("ar") else Locale.ENGLISH)
        }).resources
    }
}

internal val LocalGardenText = staticCompositionLocalOf<Resources> { error("Garden resources missing") }

internal val Track.title: Int
    get() = when (this) {
        Track.ARABIC -> R.string.garden_arabic
        Track.ENGLISH -> R.string.garden_english
        Track.NUMBERS -> R.string.garden_numbers
    }

@Composable
internal fun GardenEntry(isArabic: Boolean, onClick: () -> Unit) {
    val text = gardenResources(isArabic)
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("garden_open"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowerBed(3, 3, Modifier.size(84.dp, 66.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f)) {
                Text(text.getString(R.string.garden_title), fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium)
                Text(text.getString(R.string.garden_entry), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
internal fun GardenScreen(owner: String, store: GardenProgressStore, isArabic: Boolean, onBack: () -> Unit) {
    val state = remember(store, owner) { store.observe(owner) }
    val progress by state.collectAsState(initial = null)
    val ready = progress
    if (ready == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        GardenContent(ready, isArabic, { store.collectFlower(owner, it) }, onBack,
            { store.finishMission(owner, it) }, { store.finishAdventure(owner, it) })
    }
}

private val roundSaver = Saver<GardenRound?, IntArray>(
    save = { r ->
        r?.let {
            intArrayOf(it.track.ordinal, it.seed, it.position, it.wrong, it.picked, if (it.solved) 1 else 0) +
                it.order.toIntArray()
        }
    },
    restore = {
        GardenRound(Track.entries[it[0]], it.drop(6), it[1], it[2], it[3], it[4], it[5] == 1)
    }
)

@Composable
internal fun GardenContent(
    progress: GardenProgress,
    isArabic: Boolean,
    onLearned: (GardenRound) -> Unit,
    onBack: () -> Unit,
    onMission: (Mission) -> Unit = {},
    onAdventure: (SpatialWorld) -> Unit = {}
) {
    val text = gardenResources(isArabic)
    var round by rememberSaveable(stateSaver = roundSaver) { mutableStateOf<GardenRound?>(null) }
    var drawing by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var eastern by rememberSaveable { mutableStateOf(isArabic) }
    var adventure by rememberSaveable { mutableStateOf(false) }
    var spatial by rememberSaveable { mutableStateOf(false) }
    val current = round
    val back: () -> Unit = {
        when {
            spatial -> spatial = false
            adventure -> adventure = false
            drawing -> drawing = false
            round != null -> {
                finished = false
                round = null
            }
            else -> onBack()
        }
    }
    BackHandler(enabled = spatial || adventure || drawing || current != null, onBack = back)
    val voice = rememberGardenVoice()
    CompositionLocalProvider(LocalGardenText provides text, LocalGardenVoice provides voice) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back, modifier = Modifier.testTag("garden_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, text.getString(R.string.garden_back))
                }
                val heading = when {
                    drawing -> R.string.garden_sketch
                    current != null -> current.track.title
                    else -> R.string.garden_title
                }
                Text(text.getString(heading), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                if (drawing) {
                    TextButton(onClick = back, modifier = Modifier.testTag("garden_done")) {
                        Text(text.getString(R.string.garden_done))
                    }
                }
            }
            key(spatial, adventure, current?.seed, current?.position, drawing, finished) {
                DisposableEffect(voice) { onDispose { voice.stop() } }
                val scroll = rememberScrollState()
                Column(
                    Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(scroll)
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (progress.unavailable) {
                        Text(text.getString(R.string.garden_save_error), color = MaterialTheme.colorScheme.error)
                    }
                    when {
                        spatial -> SpatialAdventure(isArabic, progress.learned, onAdventure, scroll)
                        adventure -> JourneyMap(isArabic, progress.learned, onMission, scroll)
                        drawing -> SketchPad(current, eastern)
                        current == null -> {
                            JourneyEntry(isArabic) { adventure = true }
                            SpatialEntry(isArabic) { spatial = true }
                            GardenMenu(progress, isArabic, onDraw = { drawing = true }) {
                                round = GardenRound.start(it, progress.learned)
                            }
                        }
                        finished -> {
                            FlowerBed(current.flowers, current.order.size,
                                Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(26.dp)))
                            Text(text.getString(R.string.garden_finished), Modifier.testTag("garden_complete"),
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(text.getString(R.string.garden_flowers, current.flowers.digits(isArabic),
                                current.order.size.digits(isArabic)))
                            Button(onClick = {
                                val completed = current.order.map { current.track.id(it) }
                                round = GardenRound.start(current.track, progress.learned + completed)
                                finished = false
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("garden_again")) {
                                Text(text.getString(R.string.garden_again))
                            }
                            OutlinedButton(onClick = back,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("garden_menu")) {
                                Text(text.getString(R.string.garden_menu))
                            }
                        }
                        else -> GardenQuestion(
                            round = current,
                            learned = progress.learned,
                            isArabic = isArabic,
                            eastern = eastern,
                            onToggleDigits = { eastern = !eastern },
                            onChoose = { round = GardenRound.start(current.track, progress.learned, it) },
                            onPick = { round = round?.pick(it) },
                            onAnswer = { answer ->
                                val before = round
                                if (before != null && !before.solved && before.target == current.target) {
                                    val next = before.answer(answer)
                                    round = next
                                    if (next.solved) onLearned(next)
                                }
                            },
                            onTrace = { drawing = true },
                            onNext = {
                                if (current.last) finished = true else round = current.next()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GardenMenu(progress: GardenProgress, isArabic: Boolean, onDraw: () -> Unit, onPlay: (Track) -> Unit) {
    val text = LocalGardenText.current
    val colours = MaterialTheme.colorScheme
    val count = Track.entries.sumOf { track -> track.lessons.indices.count { track.id(it) in progress.learned } }
    val total = Track.entries.sumOf { it.lessons.size }
    FlowerBed((count * 5 + total - 1) / total, 5,
        Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(26.dp)))
    Text(text.getString(R.string.garden_welcome), style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold)
    Text(text.getString(R.string.garden_intro), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Track.entries.forEach { track ->
        val found = track.lessons.indices.count { track.id(it) in progress.learned }
        val colour = when (track) {
            Track.ARABIC -> colours.primaryContainer
            Track.ENGLISH -> colours.secondaryContainer
            Track.NUMBERS -> colours.tertiaryContainer
        }
        Card(onClick = { onPlay(track) },
            modifier = Modifier.fillMaxWidth().testTag("garden_${track.name}"),
            colors = CardDefaults.cardColors(containerColor = colour), shape = RoundedCornerShape(22.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val example = when (track) {
                    Track.ARABIC -> "أ ب"
                    Track.ENGLISH -> "Aa"
                    Track.NUMBERS -> 123.digits(isArabic)
                }
                Text(example, Modifier.widthIn(min = 56.dp), textAlign = TextAlign.Center,
                    fontSize = 27.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black)
                Column(Modifier.weight(1f)) {
                    Text(text.getString(track.title), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Text(text.getString(R.string.garden_flowers, found.digits(isArabic),
                        track.lessons.size.digits(isArabic)), style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
    }
    OutlinedCard(onClick = onDraw, modifier = Modifier.fillMaxWidth().testTag("garden_studio"),
        shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Palette, null, Modifier.size(34.dp), tint = colours.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(text.getString(R.string.garden_sketch), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text(text.getString(R.string.garden_sketch_intro), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
    if (!progress.unavailable) {
        Text(text.getString(R.string.garden_local), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    }
}
