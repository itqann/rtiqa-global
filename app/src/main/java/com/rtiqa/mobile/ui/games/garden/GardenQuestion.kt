package com.rtiqa.mobile.ui.games.garden

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.mobile.R

@Composable
internal fun GardenQuestion(
    round: GardenRound,
    learned: Set<String>,
    isArabic: Boolean,
    eastern: Boolean,
    onToggleDigits: () -> Unit,
    onChoose: (Int) -> Unit,
    onPick: (Int) -> Unit,
    onAnswer: (Int) -> Unit,
    onTrace: () -> Unit,
    onNext: () -> Unit
) {
    val text = LocalGardenText.current
    val numbers = round.track == Track.NUMBERS
    val lesson = round.lesson
    var choosing by rememberSaveable { mutableStateOf(false) }
    val pickerTitle = text.getString(if (numbers) R.string.garden_choose_number else R.string.garden_choose_letter)
    if (choosing) {
        LessonPicker(round.track, pickerTitle, learned, eastern, onClose = { choosing = false }) {
            choosing = false
            onChoose(it)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text.getString(R.string.garden_flowers, round.flowers.digits(isArabic), round.order.size.digits(isArabic)),
            modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { choosing = true }, modifier = Modifier.testTag("garden_picker")) {
            Text(pickerTitle)
        }
    }
    FlowerBed(round.flowers, round.order.size,
        Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(20.dp)))
    Text(text.getString(if (numbers) R.string.garden_question_count else R.string.garden_question_letter),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    if (numbers) {
        FruitBasket(round, eastern, onPick)
        TextButton(onClick = onToggleDigits, modifier = Modifier.testTag("garden_digits")) {
            Text(text.getString(R.string.garden_switch_digits, 123.digits(!eastern)))
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            WordPicture(lesson)
            Text(lesson.word, fontSize = 34.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f, fill = false).testTag("garden_word"))
        }
    }
    if (!numbers || round.solved) {
        val inArabic = if (numbers) isArabic else round.track == Track.ARABIC
        val spoken = when {
            numbers -> if (isArabic) lesson.arabicWord else lesson.word
            round.solved -> "${lesson.name}. ${lesson.word}"
            else -> lesson.word
        }
        ListenButton(spoken, inArabic)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        round.options.forEach { option ->
            val missed = round.isWrong(option)
            val matched = round.solved && option == round.target
            val colours = MaterialTheme.colorScheme
            val tile = when {
                matched -> colours.tertiaryContainer
                missed -> colours.errorContainer
                else -> colours.surfaceVariant
            }
            val symbol = if (numbers) option.digits(eastern) else round.track.lessons[option].symbol
            Surface(onClick = { onAnswer(option) }, enabled = !round.solved && !missed,
                shape = RoundedCornerShape(20.dp), color = tile,
                modifier = Modifier.weight(1f).heightIn(min = 76.dp).testTag("garden_answer_$option")) {
                Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                    Text(symbol, fontSize = 34.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold)
                    if (matched) {
                        Icon(Icons.Default.CheckCircle, text.getString(R.string.garden_correct),
                            Modifier.size(18.dp).align(Alignment.TopEnd))
                    } else if (missed) {
                        Text("×", Modifier.align(Alignment.TopEnd), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    val feedback = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("garden_feedback")
    if (round.solved) {
        val detail = when (round.track) {
            Track.ARABIC -> "${lesson.symbol}  ·  ${lesson.name}  ·  ${lesson.word}"
            Track.ENGLISH -> "${lesson.symbol} ${lesson.alternate}  ·  ${lesson.word}"
            Track.NUMBERS -> "${lesson.alternate} = ${lesson.symbol}  ·  ${if (isArabic) lesson.arabicWord else lesson.word}"
        }
        Text(text.getString(R.string.garden_correct) + "\n" + detail, feedback,
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onTrace,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("garden_trace"),
                contentPadding = PaddingValues(8.dp)) {
                Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(text.getString(R.string.garden_trace), textAlign = TextAlign.Center)
            }
            Button(onClick = onNext,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("garden_next"),
                contentPadding = PaddingValues(8.dp)) {
                Text(text.getString(if (round.last) R.string.garden_finish else R.string.garden_next),
                    textAlign = TextAlign.Center)
            }
        }
    } else if (round.wrong != 0) {
        Text(text.getString(if (numbers) R.string.garden_try_number else R.string.garden_try_letter), feedback,
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun FruitBasket(round: GardenRound, eastern: Boolean, onPick: (Int) -> Unit) {
    val text = LocalGardenText.current
    if (round.target == 0) {
        EmptyBasket()
        Text(text.getString(R.string.garden_empty), Modifier.testTag("garden_empty"))
        return
    }
    Text(text.getString(R.string.garden_touch), textAlign = TextAlign.Center)
    val pickedDescription = text.getString(R.string.garden_picked)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        (0 until round.target).chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.Center) {
                row.forEach { index ->
                    val picked = round.isPicked(index)
                    val label = text.getString(R.string.garden_fruit, (index + 1).digits(eastern))
                    IconButton(
                        onClick = { onPick(index) }, enabled = !picked && !round.solved,
                        modifier = Modifier.size(48.dp).testTag("garden_fruit_$index").semantics {
                            contentDescription = label
                            if (picked) stateDescription = pickedDescription
                        }
                    ) {
                        if (picked) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        else Text(round.lesson.picture, fontSize = 26.sp, lineHeight = 34.sp,
                            modifier = Modifier.clearAndSetSemantics {})
                    }
                }
            }
        }
    }
    Text(text.getString(R.string.garden_basket, round.counted.digits(eastern)), fontWeight = FontWeight.Bold,
        modifier = Modifier.testTag("garden_basket").semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun LessonPicker(
    track: Track,
    title: String,
    learned: Set<String>,
    eastern: Boolean,
    onClose: () -> Unit,
    onChoose: (Int) -> Unit
) {
    val text = LocalGardenText.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            val direction = if (track == Track.ARABIC) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    track.lessons.indices.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { index ->
                                val lesson = track.lessons[index]
                                val symbol = if (track == Track.NUMBERS) index.digits(eastern) else lesson.symbol
                                val learnedHere = track.id(index) in learned
                                TextButton(onClick = { onChoose(index) },
                                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("garden_tile_$index"),
                                    contentPadding = PaddingValues(2.dp)) {
                                    Text(symbol, fontSize = 22.sp, lineHeight = 30.sp)
                                    if (learnedHere) {
                                        Icon(Icons.Default.CheckCircle, text.getString(R.string.garden_correct),
                                            Modifier.size(14.dp))
                                    }
                                }
                            }
                            if (row.size < 4) Spacer(Modifier.weight((4 - row.size).toFloat()))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, modifier = Modifier.testTag("garden_close_picker")) {
                Text(text.getString(R.string.garden_close))
            }
        }
    )
}
