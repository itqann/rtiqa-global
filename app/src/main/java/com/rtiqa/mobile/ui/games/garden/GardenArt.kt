package com.rtiqa.mobile.ui.games.garden

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

private val petals = listOf(Color(0xFFFF6384), Color(0xFFFFB223), Color(0xFF9863E7), Color(0xFFED538B), Color(0xFF347AE2))
private val leaf = Color(0xFF14715B)

/** One bud per question, growing in reading order. The accompanying text announces the same progress. */
@Composable
internal fun FlowerBed(bloomed: Int, total: Int, modifier: Modifier) {
    val progress by animateFloatAsState(bloomed.toFloat(), tween(360), label = "bloom")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFFACECF4), Color(0xFFE6FAEF))))
        val sun = Offset(w * .1f, h * .25f)
        drawCircle(Color(0xFFFFF1AD), h * .19f, sun)
        drawCircle(Color(0xFFFFC343), h * .14f, sun)
        for (x in listOf(.34f, .83f)) {
            val y = if (x < .5f) .16f else .24f
            drawCircle(Color.White, h * .102f, Offset(w * x, h * y))
            drawRoundRect(Color.White, Offset(w * x - h * .19f, h * (y - .02f)),
                Size(h * .38f, h * .12f), CornerRadius(h * .06f))
        }
        drawOval(Color(0xFF8CD9AD), Offset(w * .12f, h * .55f), Size(w * 1.25f, h * .9f))
        drawOval(Color(0xFF4ABB94), Offset(-w * .35f, h * .68f), Size(w * 1.4f, h * .75f))
        val radius = min(w / total * .19f, h * .16f)
        repeat(total) { i ->
            val x = w * ((if (rtl) total - i - 1 else i) + .5f) / total
            val growth = (progress - i).coerceIn(0f, 1f)
            val y = h * (.68f - .2f * growth + .055f * (i % 2))
            val bud = Offset(x, y)
            drawLine(leaf, bud, Offset(x, h * .91f), radius * .23f, StrokeCap.Round)
            for (side in listOf(-1, 1)) {
                val stem = Offset(x, h * .85f)
                rotate(side * 48f, stem) {
                    drawOval(leaf, Offset(x - radius * .25f, stem.y - radius * .84f),
                        Size(radius * .5f, radius * .9f))
                }
            }
            if (growth < .05f) drawCircle(leaf, radius * .4f, bud)
            else scale(growth, growth, bud) {
                repeat(6) {
                    rotate(it * 60f, bud) {
                        drawCircle(petals[i % petals.size], radius * .49f, Offset(x, y - radius * .68f))
                    }
                }
                drawCircle(Color(0xFFFFE16A), radius * .55f, bud)
                for (sign in listOf(-1, 1)) {
                    drawCircle(Color(0xFF58382C), radius * .075f, Offset(x + radius * .2f * sign, y))
                }
            }
        }
    }
}

@Composable
internal fun WordPicture(lesson: Lesson) {
    // Draw the two objects without a matching pictograph on older Android versions.
    when (lesson.symbol) {
        "ر", "X" -> Canvas(Modifier.size(94.dp)) {
            scale(size.width / 100f, size.height / 100f, Offset.Zero) {
                if (lesson.symbol == "ر") pomegranate() else xylophone()
            }
        }
        else -> Text(lesson.picture, fontSize = 70.sp, lineHeight = 88.sp, modifier = Modifier.clearAndSetSemantics {})
    }
}

private fun DrawScope.pomegranate() {
    val red = Color(0xFFBD244D)
    drawPath(Path().apply {
        moveTo(38f, 29f)
        lineTo(32f, 9f)
        lineTo(45f, 16f)
        lineTo(50f, 4f)
        lineTo(57f, 16f)
        lineTo(67f, 9f)
        lineTo(60f, 29f)
        close()
    }, red)
    drawCircle(red, 37f, Offset(50f, 56f))
    drawCircle(Color(0xFFFFD4B2), 31f, Offset(50f, 56f))
    for (row in -2..2) for (column in -2..2) {
        if (row * row + column * column <= 5) {
            val p = Offset(50f + column * 11f, 56f + row * 11f)
            drawCircle(Color(0xFFE83355), 5f, p)
            drawCircle(Color(0xFFFF91A4), 1.6f, p - Offset(1.5f, 1.5f))
        }
    }
}

private fun DrawScope.xylophone() {
    drawRoundRect(Color(0xFF955231), Offset(4f, 43f), Size(92f, 24f), CornerRadius(6f))
    petals.forEachIndexed { i, colour ->
        val x = 8f + i * 17.5f
        drawRoundRect(colour, Offset(x, 18f + i * 5f), Size(14f, 74f - 10f * i), CornerRadius(4f))
        drawCircle(Color.White, 2f, Offset(x + 7f, 27f + i * 5f))
    }
    drawLine(Color(0xFF774023), Offset(51f, 30f), Offset(92f, 7f), 5f, StrokeCap.Round)
    drawCircle(leaf, 9f, Offset(51f, 30f))
}

@Composable
internal fun EmptyBasket() {
    Canvas(Modifier.size(90.dp, 72.dp)) {
        val w = size.width
        val h = size.height
        drawArc(Color(0xFF99502B), 180f, 180f, false, Offset(w * .18f, h * .1f),
            Size(w * .64f, h * .76f), style = Stroke(5.dp.toPx()))
        drawPath(Path().apply {
            moveTo(w * .05f, h * .47f)
            lineTo(w * .95f, h * .47f)
            lineTo(w * .82f, h * .93f)
            lineTo(w * .18f, h * .93f)
            close()
        }, Color(0xFFE7A142))
        for (column in 1..5) {
            val x = w * (.5f + (column - 3) * .13f)
            drawLine(Color(0xFFB16925), Offset(x, h * .59f), Offset(x, h * .84f), 3.dp.toPx(), StrokeCap.Round)
        }
        drawRoundRect(Color(0xFF99502B), Offset(0f, h * .42f), Size(w, h * .12f), CornerRadius(8f))
    }
}
