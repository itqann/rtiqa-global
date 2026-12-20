package com.rtiqa.mobile.ui.games.garden

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
internal fun Crossing(m: Mission, step: Int, options: List<String>, ar: Boolean, choose: (String) -> Unit) {
    val progress by animateFloatAsState(step.toFloat() / m.parts.size, tween(420), label = "crossing")
    val rtl = m.id.startsWith("journey.2.ar.")
    val message = m.kind == Challenge.SENTENCE
    Text(if (message) {
        if (ar) "أوصل الرسالة إلى الضفة الأخرى بترتيب الكلمات" else "Put the words in order to deliver the letter"
    } else if (ar) "اختر الحرف التالي ليعبر الروبوت النهر" else "Choose the next letter to help the robot cross")
    Canvas(Modifier.fillMaxWidth().height(125.dp).clip(RoundedCornerShape(20.dp)).testTag("journey_river")) {
        val w = size.width
        val h = size.height
        fun x(t: Float) = w * (.09f + .82f * (if (rtl) 1f - t else t))
        drawRect(Color(0xFF2385AA))
        for (i in 0..13) {
            val px = w * ((i * 37) % 100) / 100f
            val py = h * (if (i % 2 == 0) .14f else .82f) + h * (i % 3) * .04f
            drawLine(Color(0xFF91DAEA), Offset(px, py), Offset(px + w * .04f, py), 2.dp.toPx())
        }
        for (t in listOf(0f, 1f)) {
            drawCircle(Color(0xFF78B95B), h * .45f, Offset(x(t), h * .56f))
        }
        val plank = w * .82f / m.parts.size
        for (i in m.parts.indices) {
            val centre = x((i + .5f) / m.parts.size)
            drawRoundRect(if (i < step) Color(0xFFFFD58A) else Color(0x65436A7B),
                Offset(centre - plank * .46f, h * .54f), Size(plank * .92f, h * .15f), CornerRadius(5f))
        }
        val cx = x(progress)
        val r = minOf(h * .145f, w * .068f)
        val cy = h * .50f - r
        drawRoundRect(Color.White, Offset(cx - r, cy - r), Size(2*r, 2*r), CornerRadius(r * .4f))
        val dark = Color(0xFF143455)
        if (message) {
            for (side in listOf(-1, 1)) drawLine(dark, Offset(cx + side*r, cy - r*.7f),
                Offset(cx, cy + r*.25f), 2.dp.toPx())
        } else {
            for (side in listOf(-1, 1)) drawCircle(dark, r*.16f, Offset(cx + side*r*.4f, cy))
            drawLine(dark, Offset(cx, cy-r), Offset(cx, cy-r*1.4f), 2.dp.toPx())
            drawCircle(Color(0xFFFFBF49), r*.22f, Offset(cx, cy-r*1.4f))
        }
    }
    if (step == m.parts.size) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            ElevatedButton(onClick = { choose(option) }, modifier = Modifier.weight(1f)
                .heightIn(min = 60.dp).testTag("choice_$option"), contentPadding = PaddingValues(4.dp)) {
                Text(if (option == " ") (if (ar) "مسافة" else "Space") else option,
                    fontSize = if (message) 17.sp else 24.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
