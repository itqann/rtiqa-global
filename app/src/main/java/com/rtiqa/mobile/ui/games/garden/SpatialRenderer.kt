package com.rtiqa.mobile.ui.games.garden

import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.min

internal data class Point3(val x: Float, val y: Float, val z: Float)
internal data class ScreenPoint(val x: Float, val y: Float, val depth: Float)

/**
 * Perspective camera in a genuine three-axis world. No GL context, browser, bitmaps, shaders
 * or continuous game loop: Android draws a small set of projected, depth-sorted polygons.
 */
internal fun projectWorld(point: Point3, width: Float, height: Float): ScreenPoint {
    val axis = .70710677f
    val depth = (12f - point.y + point.z + 8f) * axis
    val lens = min(width, height) * 2.05f / depth.coerceAtLeast(.1f)
    return ScreenPoint(width / 2 + point.x * lens, height * .48f -
        (point.y + point.z - 4f) * axis * lens, depth)
}

private data class Solid(val x: Float, val y: Float, val z: Float,
    val w: Float, val h: Float, val d: Float, val color: Color)
private data class Face(val points: List<Point3>, val color: Color)
private data class Label3(val point: Point3, val value: String)

private fun Solid.faces(): List<Face> {
    val l = x - w / 2; val r = x + w / 2
    val f = z - d / 2; val b = z + d / 2
    val top = y + h
    fun p(x: Float, y: Float, z: Float) = Point3(x, y, z)
    fun tint(factor: Float) = color.copy(red = color.red * factor, green = color.green * factor, blue = color.blue * factor)
    return buildList {
        // Camera is above and in front; only the three potentially visible faces are needed.
        add(Face(listOf(p(l, top, f), p(r, top, f), p(r, top, b), p(l, top, b)), color))
        add(Face(listOf(p(l, y, f), p(r, y, f), p(r, top, f), p(l, top, f)), tint(.73f)))
        if (x < 0) add(Face(listOf(p(r, y, f), p(r, y, b), p(r, top, b), p(r, top, f)), tint(.87f)))
        if (x > 0) add(Face(listOf(p(l, y, b), p(l, y, f), p(l, top, f), p(l, top, b)), tint(.87f)))
    }
}

private fun DrawScope.polygon(points: List<Point3>, color: Color) {
    val projected = points.map { projectWorld(it, size.width, size.height) }
    drawPath(Path().apply {
        moveTo(projected.first().x, projected.first().y)
        projected.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }, color)
}

@Composable
internal fun SpatialRenderer(world: SpatialWorld, ar: Boolean) {
    val playerX by animateFloatAsState(world.player.x.toFloat(), tween(130), label = "worldX")
    val playerZ by animateFloatAsState(world.player.z.toFloat(), tween(130), label = "worldZ")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    val level = world.level
    val solids = remember(world.built, world.collected, world.complete, level) {
        buildList {
            fun cube(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, color: Long) =
                add(Solid(x, y, z, w, h, d, Color(color)))
            // Original low-poly trees along the edges, away from walkable puzzle objects.
            for (x in listOf(-3.25f, 3.25f)) for (z in listOf(.5f, 7f)) {
                cube(x, 0f, z, .15f, .58f, .15f, 0xFF9A6642)
                cube(x, .45f, z, .66f, .58f, .66f, 0xFF368E58)
                cube(x, .85f, z, .42f, .38f, .42f, 0xFF49AB68)
            }
            // Destination architecture has a different silhouette in each adventure.
            when (level.kind) {
                WorldKind.BRIDGE -> {
                    for (i in 0 until world.built) {
                        cube(0f, 0f, 3f + i, 1f, .15f, .91f, 0xFFC88C4E)
                        cube(-.43f, .15f, 3f + i, .09f, .25f, .91f, 0xFFE2B775)
                        cube(.43f, .15f, 3f + i, .09f, .25f, .91f, 0xFFE2B775)
                    }
                    for (obj in world.objects) for (i in 0 until obj.value) {
                        val x = obj.cell.x + (i - (obj.value - 1) / 2f) * .26f
                        cube(x, .06f, obj.cell.z.toFloat(), .25f, .14f, .44f, 0xFFE4AF67)
                    }
                    cube(0f, 0f, 8.35f, 1.32f, .94f, .54f, 0xFFF3DDA3)
                    cube(0f, .94f, 8.35f, 1.5f, .20f, .72f, 0xFFD4764A)
                }
                WorldKind.FARM -> {
                    world.objects.forEachIndexed { i, obj ->
                        val x = obj.cell.x.toFloat(); val z = obj.cell.z.toFloat()
                        cube(x, 0f, z, .86f, .05f, .78f, 0xFF976443)
                        if (!world.isTaken(i)) {
                            if (obj.value == 0) {
                                cube(x, .05f, z, .48f, .42f, .48f, 0xFFE85C4F)
                                cube(x, .47f, z, .12f, .17f, .12f, 0xFF519B40)
                            } else {
                                cube(x, .05f, z, .25f, .55f, .30f, 0xFFF6A53F)
                                cube(x, .59f, z, .43f, .12f, .24f, 0xFF509A43)
                            }
                        }
                    }
                    cube(0f, 0f, 8.3f, 1.5f, .78f, .65f, 0xFFEFCD9F)
                    for (i in -2..2) cube(i * .34f, .78f, 8.3f, .33f, .13f, .84f,
                        if (i % 2 == 0) 0xFFB84645 else 0xFFF8E9B8)
                }
                WorldKind.ISLAND -> {
                    world.objects.forEachIndexed { i, obj ->
                        if (!world.isTaken(i)) {
                            cube(obj.cell.x.toFloat(), 0f, obj.cell.z.toFloat(), .72f, .15f, .72f, 0xFF8F9BBA)
                            cube(obj.cell.x.toFloat(), .15f, obj.cell.z.toFloat(), .60f, .62f, .41f, 0xFF9D7CC8)
                        }
                    }
                    for (x in listOf(-.62f, .62f)) cube(x, 0f, 8f, .27f, 1.25f, .34f, 0xFF7B6BB5)
                    cube(0f, 1.25f, 8f, 1.55f, .27f, .41f, 0xFFC3A8E8)
                    if (world.count < level.word.length) cube(0f, 0f, 8.16f, .83f, 1.18f, .12f, 0xFF9B84C0)
                }
            }
        }
    }
    val labels = remember(world.collected, level) {
        world.objects.mapIndexedNotNull { i, obj ->
            if (level.kind != WorldKind.BRIDGE && world.isTaken(i)) null
            else Label3(Point3(obj.cell.x.toFloat(), .95f, obj.cell.z.toFloat()), obj.label)
        } + Label3(Point3(0f, 1.25f, 7.8f), when (level.kind) {
            WorldKind.BRIDGE -> "🏁"
            WorldKind.FARM -> "🛒"
            WorldKind.ISLAND -> "🔑"
        }) + if (level.kind == WorldKind.BRIDGE) listOf(Label3(Point3(0f, .68f, 2f), "🛠")) else emptyList()
    }
    Canvas(Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(18.dp))
        .testTag("world_scene").semantics {
            contentDescription = if (ar) "عالم ثلاثي الأبعاد، استخدم أزرار الاتجاه والتفاعل" else
                "Three dimensional world, use the direction and interact buttons"
        }) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFADE1EF), Color(0xFFE5F6D4))))
        drawCircle(Color(0xFFFFDF83), size.height * .085f, Offset(size.width * .85f, size.height * .13f))
        // Grid is a physical walking surface; water is genuinely impassable until bridge spans exist.
        for (z in 8 downTo 0) for (x in -3..3) {
            val cell = WorldCell(x, z)
            val water = world.isRiver(cell)
            val tile = when {
                water -> if ((x + z) % 2 == 0) Color(0xFF479FB8) else Color(0xFF58B3C8)
                x == 0 -> Color(0xFFF3DBA7)
                level.kind == WorldKind.ISLAND -> if ((x+z)%2 == 0) Color(0xFFB9D79D) else Color(0xFFA5CA8E)
                else -> if ((x+z)%2 == 0) Color(0xFF7FBD80) else Color(0xFF90CB8A)
            }
            polygon(listOf(Point3(x-.5f, 0f, z-.5f), Point3(x+.5f, 0f, z-.5f),
                Point3(x+.5f, 0f, z+.5f), Point3(x-.5f, 0f, z+.5f)), tile)
        }
        val y = if (world.isRiver(world.player)) .15f else 0f
        val actor = listOf(
            Solid(playerX - .13f, y, playerZ, .17f, .22f, .23f, Color(0xFF293A56)),
            Solid(playerX + .13f, y, playerZ, .17f, .22f, .23f, Color(0xFF293A56)),
            Solid(playerX, y + .22f, playerZ, .46f, .47f, .34f, Color(0xFF3478D1)),
            Solid(playerX, y + .69f, playerZ, .37f, .34f, .35f, Color(0xFFFFD4A5)),
            Solid(playerX, y + 1.03f, playerZ, .46f, .13f, .44f, Color(0xFFFFC74D)),
            Solid(playerX, y + .79f, playerZ-.18f, .19f, .07f, .035f, Color(0xFF263C52))
        )
        (solids + actor).flatMap { it.faces() }.sortedByDescending { face ->
            face.points.sumOf { projectWorld(it, size.width, size.height).depth.toDouble() } / face.points.size
        }.forEach { polygon(it.points, it.color) }
        // Short labels are drawn at the actual world position, with a contrasting backplate.
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            labels.sortedByDescending { it.point.z }.forEach { label ->
                val p = projectWorld(label.point, size.width, size.height)
                paint.textSize = 15.dp.toPx()
                val half = paint.measureText(label.value) / 2 + 5.dp.toPx()
                paint.color = android.graphics.Color.rgb(27, 41, 54)
                native.drawRoundRect(p.x-half, p.y-17.dp.toPx(), p.x+half, p.y+3.dp.toPx(),
                    4.dp.toPx(), 4.dp.toPx(), paint)
                paint.color = android.graphics.Color.WHITE
                native.drawText(label.value, p.x, p.y-2.dp.toPx(), paint)
            }
        }
    }
}
