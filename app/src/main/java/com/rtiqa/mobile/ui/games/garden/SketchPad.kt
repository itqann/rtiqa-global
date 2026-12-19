package com.rtiqa.mobile.ui.games.garden

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rtiqa.mobile.R

private val brushes = listOf(
    Color(0xFF135BC7) to R.string.garden_colour_blue,
    Color(0xFFC92B46) to R.string.garden_colour_red,
    Color(0xFF007554) to R.string.garden_colour_green,
    Color(0xFFCA5709) to R.string.garden_colour_gold,
    Color(0xFF813EC4) to R.string.garden_colour_purple
)

private val shapes = mapOf(
    "" to R.string.garden_free, "○" to R.string.garden_circle, "△" to R.string.garden_triangle,
    "□" to R.string.garden_square, "☆" to R.string.garden_star
)

/**
 * A stroke starts with a negative brush marker followed by normalized coordinates.
 * Only the used prefix goes into saved instance state, bounded to 32 KiB even for long drawings.
 */
internal class SketchInk(saved: IntArray = intArrayOf()) {
    private val data = saved.copyOf(8192)
    private var used by mutableIntStateOf(saved.size)
    val empty get() = used == 0
    val full get() = used >= data.size - 1

    fun add(point: Offset, brush: Int? = null) {
        if (full || (empty && brush == null)) return
        val x = (point.x.coerceIn(0f, 1f) * 10000).toInt()
        val y = (point.y.coerceIn(0f, 1f) * 10000).toInt()
        val packed = x * 10001 + y
        var end = used
        if (brush != null) data[end++] = -brush - 1
        else if (data[end - 1] == packed) return
        data[end++] = packed
        used = end
    }

    fun undo() {
        var cut = used
        while (cut > 0 && data[--cut] >= 0) { /* find start of stroke */ }
        used = cut
    }

    fun clear() { used = 0 }
    fun snapshot() = data.copyOf(used)

    fun paint(scope: DrawScope) = with(scope) {
        val end = used
        val width = 8.dp.toPx()
        fun decode(value: Int) = Offset(
            value / 10001 * size.width / 10000f, value % 10001 * size.height / 10000f
        )
        var index = 0
        while (index < end) {
            val colour = brushes[-data[index++] - 1].first
            val first = decode(data[index++])
            if (index == end || data[index] < 0) {
                // A tap is meaningful, particularly for Arabic letters with dots.
                drawCircle(colour, width / 2, first)
            } else {
                val path = Path().apply { moveTo(first.x, first.y) }
                while (index < end && data[index] >= 0) {
                    val p = decode(data[index++])
                    path.lineTo(p.x, p.y)
                }
                drawPath(path, colour, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
internal fun SketchPad(round: GardenRound?, eastern: Boolean) {
    val text = LocalGardenText.current
    val guides = if (round == null) shapes.keys.toList() else {
        val lesson = round.lesson
        val symbols = listOf(lesson.symbol, lesson.alternate)
        val ordered = if (round.track == Track.NUMBERS && eastern) symbols.reversed() else symbols
        ordered.distinct() + ""
    }
    var guide by rememberSaveable { mutableStateOf(guides.first()) }
    var brush by rememberSaveable { mutableIntStateOf(0) }
    val ink = rememberSaveable(saver = Saver<SketchInk, IntArray>({ it.snapshot() }, { SketchInk(it) })) {
        SketchInk()
    }
    Text(text.getString(if (guide.isEmpty()) R.string.garden_draw_hint else R.string.garden_trace_hint),
        textAlign = TextAlign.Center)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        guides.forEachIndexed { index, symbol ->
            val name = shapes[symbol]?.let { text.getString(it) } ?: symbol
            FilterChip(selected = guide == symbol, onClick = { guide = symbol },
                modifier = Modifier.heightIn(min = 48.dp).testTag("garden_guide_$index"),
                label = { Text(if (symbol.isEmpty() || round != null) name else "$symbol $name") })
        }
    }
    val guidePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD4DEEE.toInt() } }
    val board = text.getString(R.string.garden_board)
    Canvas(
        Modifier.widthIn(max = 356.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp))
            .background(Color.White).testTag("garden_canvas").semantics { contentDescription = board }
            .pointerInput(ink, brush) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun normalize(p: Offset) = Offset(p.x / size.width, p.y / size.height)
                    ink.add(normalize(down.position), brush)
                    down.consume()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || change.isConsumed) break
                        ink.add(normalize(change.position))
                        change.consume()
                    }
                }
            }
    ) {
        val step = size.width / 12f
        for (x in 1..11) for (y in 1..11) drawCircle(Color(0xFFE1E8F2), 1.dp.toPx(), Offset(step * x, step * y))
        if (guide.isNotEmpty()) {
            val bounds = Rect()
            guidePaint.textSize = size.width * .65f
            guidePaint.getTextBounds(guide, 0, guide.length, bounds)
            val extent = maxOf(bounds.width(), bounds.height()).coerceAtLeast(1)
            guidePaint.textSize *= (size.width * .68f / extent).coerceAtMost(1.5f)
            guidePaint.getTextBounds(guide, 0, guide.length, bounds)
            drawContext.canvas.nativeCanvas.drawText(
                guide, center.x - bounds.exactCenterX(), center.y - bounds.exactCenterY(), guidePaint
            )
        }
        ink.paint(this)
    }
    Row(horizontalArrangement = Arrangement.Center) {
        brushes.forEachIndexed { index, (colour, name) ->
            val label = text.getString(name)
            IconButton(onClick = { brush = index },
                modifier = Modifier.size(48.dp).testTag("garden_colour_$index").semantics {
                    contentDescription = label
                    selected = brush == index
                }) {
                Box(Modifier.size(36.dp).background(colour, CircleShape), contentAlignment = Alignment.Center) {
                    if (brush == index) Icon(Icons.Default.Check, null, tint = Color.White)
                }
            }
        }
    }
    if (ink.full) Text(text.getString(R.string.garden_ink_full))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = ink::undo, enabled = !ink.empty, modifier = Modifier.testTag("garden_undo")) {
            Text(text.getString(R.string.garden_undo))
        }
        OutlinedButton(onClick = ink::clear, enabled = !ink.empty, modifier = Modifier.testTag("garden_clear")) {
            Text(text.getString(R.string.garden_clear))
        }
    }
}
