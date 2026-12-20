package com.rtiqa.mobile.ui.games.garden

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun JourneyGate(mission: Mission, solved: Boolean) {
    val open by animateFloatAsState(if (solved) 1f else 0f, tween(550), label = "gate")
    Box(Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(22.dp)),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Color(0xFFBDE7F8))
            drawCircle(Color(0xFFFFDB70), h * .15f, Offset(w * .84f, h * .24f))
            drawOval(Color(0xFF6ABB99), Offset(-w * .25f, h * .46f), Size(w, h))
            drawOval(Color(0xFF368771), Offset(w * .29f, h * .55f), Size(w, h))
            drawOval(Color(0xFFFCE3AD), Offset(center.x - h * .63f, h * .78f), Size(h * 1.26f, h))
            val wood = Color(0xFF754734)
            for (side in listOf(-1, 1)) {
                val post = center.x + side * h * .51f
                drawLine(wood, Offset(post, .1f * h), Offset(post, .9f * h), h * .07f)
                val x = center.x + side * h * (.08f + open * .37f)
                drawLine(Color(0xFFBA6943), Offset(post, .84f * h), Offset(x, .84f * h), .12f * h)
                drawCircle(Color(0xFFFFD47A), h * .05f, Offset(x, .84f * h))
            }
            drawLine(wood, Offset(center.x - h * .61f, .1f * h), Offset(center.x + h * .61f, .1f * h), h * .07f)
            drawCircle(Color.White, h * .30f, Offset(center.x, h * .47f))
        }
        when {
            mission.kind == Challenge.COUNT -> Text("🧺", fontSize = 30.sp)
            mission.picture == "🔴" -> WordPicture(Track.ARABIC.lessons.first { it.symbol == "ر" })
            mission.picture == "🎶" -> WordPicture(Track.ENGLISH.lessons.first { it.symbol == "X" })
            else -> Text(mission.picture, fontSize = 30.sp)
        }
    }
}
