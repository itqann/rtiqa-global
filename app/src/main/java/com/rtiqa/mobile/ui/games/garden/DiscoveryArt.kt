package com.rtiqa.mobile.ui.games.garden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Each district lights up as its lessons are mastered; progress cannot expire. */
@Composable
internal fun LearningTown(chapters: List<Chapter>, done: Set<String>) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val palette = listOf(0xFFEC795D, 0xFF427CA9, 0xFF9E74BF, 0xFFF3B54A,
        0xFF3A9680, 0xFF617CCB, 0xFFBC547B, 0xFF727BB0)
    Canvas(Modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(22.dp)).testTag("journey_world")) {
        val w = size.width
        val h = size.height
        drawRect(Color(0xFFBDEBF3))
        drawCircle(Color(0xFFFFDA75), h * .14f, Offset(w * .16f, h * .17f))
        drawOval(Color(0xFF87CE9D), Offset(-w * .08f, h * .18f), Size(w * 1.16f, h))
        drawRoundRect(Color(0xFFF8E3B4), Offset(w * .02f, h * .54f), Size(w * .96f, h * .13f), CornerRadius(h * .06f))
        chapters.forEachIndexed { i, route ->
            val ratio = route.missions.count { it.id in done }.toFloat() / route.missions.size
            val col = i % 4
            val x = w * ((if (rtl) 3 - col else col) + .5f) / 4f
            val y = h * (if (i < 4) .49f else .91f)
            val width = w * .135f
            val height = h * .22f
            val wall = if (ratio > 0f) Color(0xFFFFF1D7) else Color(0xFFDAE4DD)
            val roof = if (ratio > 0f) Color(palette[i % palette.size]) else Color(0xFF879F9A)
            drawRoundRect(wall, Offset(x - width / 2, y - height), Size(width, height), CornerRadius(h * .025f))
            drawPath(Path().apply {
                moveTo(x - width * .66f, y - height)
                lineTo(x, y - height * 1.52f)
                lineTo(x + width * .66f, y - height)
                close()
            }, roof)
            for (side in listOf(-1, 1)) {
                drawRoundRect(if (ratio >= .5f) Color(0xFFFFD66D) else Color(0xFFA3BDBB),
                    Offset(x + side * width * .27f - width * .10f, y - height * .76f),
                    Size(width * .20f, height * .31f), CornerRadius(h * .015f))
            }
            drawRoundRect(if (ratio == 1f) Color(0xFF27745E) else Color(0xFF9EAC9F),
                Offset(x - width * .12f, y - height * .38f), Size(width * .24f, height * .38f),
                CornerRadius(h * .012f))
            drawRoundRect(Color(0xFF57796D), Offset(x - width / 2, y + h * .025f),
                Size(width, h * .035f), CornerRadius(h * .02f))
            if (ratio > 0f) drawRoundRect(Color(0xFFFFDA75), Offset(x - width / 2, y + h * .025f),
                Size(width * ratio, h * .035f), CornerRadius(h * .02f))
        }
    }
}

/** A repeating mosaic physically fills in a tile at a time, not merely a question score. */
@Composable
internal fun PatternBoard(mission: Mission, step: Int) {
    val tiles = mission.patternPrefix + mission.parts.mapIndexed { i, tile -> if (i < step) tile else "?" }
    Column(Modifier.fillMaxWidth().testTag("journey_pattern"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        tiles.chunked(mission.parts.size).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { tile ->
                    Box(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (tile == "?") MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center) {
                        Text(tile, fontSize = 27.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
