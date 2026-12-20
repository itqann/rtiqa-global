package com.rtiqa.mobile.ui.games.garden

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

// Render the same device glyph for the visible guide and its hit map.
private fun guide(symbol: String): Bitmap {
    val size = TRACE_SIDE * 6
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size.toFloat()
        color = 0xFFABC1DC.toInt()
    }
    val box = Rect()
    paint.getTextBounds(symbol, 0, symbol.length, box)
    paint.textSize *= size * .68f / maxOf(1, box.width(), box.height())
    paint.getTextBounds(symbol, 0, symbol.length, box)
    android.graphics.Canvas(bitmap).drawText(symbol, size / 2f - box.exactCenterX(),
        size / 2f - box.exactCenterY(), paint)
    return bitmap
}

@Composable
internal fun TraceLetter(symbol: String, ar: Boolean, complete: () -> Unit) {
    val bitmap = remember(symbol) { guide(symbol) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val target = remember(bitmap) {
        BooleanArray(TRACE_SIDE * TRACE_SIDE) { cell ->
            val left = cell % TRACE_SIDE * 6
            val top = cell / TRACE_SIDE * 6
            (top until top + 6).any { y ->
                (left until left + 6).any { x -> (bitmap.getPixel(x, y) ushr 24) > 96 }
            }
        }
    }
    var ink by rememberSaveable(symbol) { mutableStateOf(BooleanArray(TRACE_SIDE * TRACE_SIDE)) }
    var retry by rememberSaveable(symbol) { mutableStateOf(false) }
    val label = if (ar) "لوحة تتبّع $symbol" else "Trace $symbol"
    Canvas(Modifier.widthIn(max = 288.dp).fillMaxWidth().aspectRatio(1f).background(Color.White)
        .testTag("journey_trace").semantics { contentDescription = label }
        .pointerInput(symbol) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var previous = down.position
                fun mark(point: Offset) {
                    val scale = TRACE_SIDE.toFloat() / size.width.coerceAtLeast(1)
                    val steps = ((point - previous).getDistance() * scale).toInt().coerceIn(1, TRACE_SIDE * 2) + 1
                    val update = ink.copyOf()
                    for (k in 0..steps) {
                        val p = previous + (point - previous) * (k.toFloat() / steps)
                        val x = kotlin.math.floor(p.x * scale).toInt()
                        val y = kotlin.math.floor(p.y * scale).toInt()
                        if (x in 0 until TRACE_SIDE && y in 0 until TRACE_SIDE) update[y * TRACE_SIDE + x] = true
                    }
                    ink = update
                    previous = point
                    retry = false
                }
                mark(down.position)
                down.consume()
                while (true) {
                    val move = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!move.pressed || move.isConsumed) break
                    mark(move.position)
                    move.consume()
                }
            }
        }) {
        drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        val unit = size.width / TRACE_SIDE
        ink.forEachIndexed { i, hit ->
            if (hit) drawCircle(Color(0xFF104E92), unit, Offset((i % TRACE_SIDE + .5f) * unit, (i / TRACE_SIDE + .5f) * unit))
        }
    }
    if (retry) Text(if (ar) "غطِّ شكل الحرف ونقاطه وحاول البقاء على المسار" else
        "Cover the whole letter, including dots. Stay close to the guide.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { ink = BooleanArray(TRACE_SIDE * TRACE_SIDE); retry = false }) {
            Text(if (ar) "امسح" else "Clear")
        }
        Button(onClick = { if (traceAccepted(target, ink)) complete() else retry = true },
            modifier = Modifier.testTag("journey_check")) { Text(if (ar) "تحقّق" else "Check") }
    }
}
