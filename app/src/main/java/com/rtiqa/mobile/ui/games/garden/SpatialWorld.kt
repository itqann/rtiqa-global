package com.rtiqa.mobile.ui.games.garden

import kotlin.random.Random

internal enum class WorldKind { BRIDGE, FARM, ISLAND }
internal enum class WorldEvent { START, WALK, BLOCKED, PICKED, BUILT, TOO_LONG, NEED_CARGO,
    HARVEST, WRONG_CROP, BASKET_FULL, NEED_MORE, LETTER, WRONG_LETTER, NOTHING, COMPLETE }

internal data class WorldCell(val x: Int, val z: Int)
internal data class WorldObject(val cell: WorldCell, val label: String, val value: Int)

internal data class WorldLevel(val kind: WorldKind, val level: Int, val arabic: Boolean) {
    init { require(level in 1..3) }
    val id get() = "world.1.${if (arabic) "ar" else "en"}.${kind.name.lowercase(java.util.Locale.ROOT)}.$level"
    val required get() = level + 1
    val word get() = if (arabic) listOf("باب", "قلم", "كتاب")[level - 1]
        else listOf("CAT", "SUN", "BOOK")[level - 1]
    // Two distinct crops, not just a colour distinction.
    val crop get() = if (level == 2) 1 else 0
    val goal = WorldCell(0, 8)
    val objects: List<WorldObject> = when (kind) {
        WorldKind.BRIDGE -> listOf(-2, 0, 2).mapIndexed { i, x ->
            WorldObject(WorldCell(x, 1), (i + 1).digits(arabic), i + 1)
        }
        WorldKind.FARM -> listOf(
            WorldCell(-2, 2), WorldCell(2, 2), WorldCell(-2, 3), WorldCell(2, 3),
            WorldCell(-2, 4), WorldCell(2, 4), WorldCell(-2, 5), WorldCell(2, 5),
            WorldCell(-2, 6), WorldCell(2, 6)
        ).mapIndexed { i, cell ->
            val type = (i + level) % 2
            WorldObject(cell, if (type == 0) "🍎" else "🥕", type)
        }
        WorldKind.ISLAND -> {
            val distractors = (if (arabic) "سمنج" else "DXMZ").filter { it !in word }.take(2)
            val letters = (word + distractors).toList().shuffled(Random(level * 4703 + if (arabic) 37 else 13))
            val sites = listOf(WorldCell(-2, 2), WorldCell(2, 2), WorldCell(-2, 4),
                WorldCell(2, 4), WorldCell(-2, 6), WorldCell(2, 6))
            letters.mapIndexed { i, ch -> WorldObject(sites[i], ch.toString(), ch.code) }
        }
    }
    fun title(ar: Boolean): String = when (kind) {
        WorldKind.BRIDGE -> if (ar) "جسر المعرفة" else "Bridge expedition"
        WorldKind.FARM -> if (ar) "القرية الذكية" else "Smart village"
        WorldKind.ISLAND -> if (ar) "جزيرة الكلمات" else "Word island"
    }
    fun description(ar: Boolean): String = when (kind) {
        WorldKind.BRIDGE -> if (ar) "قس الأطوال وابنِ جسرًا يعبر النهر." else "Measure lengths and build a bridge across the river."
        WorldKind.FARM -> if (ar) "احصد المحصول الصحيح وسلّم الطلب إلى السوق." else "Harvest the right crop and deliver the order to market."
        WorldKind.ISLAND -> if (ar) "استكشف الجزيرة واجمع الحروف بالترتيب لفتح البوابة." else "Explore the island and collect letters in order to open the gate."
    }
}

/** Immutable, deterministic game rules; no network, clock, random rewards, or competitive XP. */
internal data class SpatialWorld(
    val level: WorldLevel,
    val player: WorldCell = WorldCell(0, 0),
    val built: Int = 0,
    val cargo: Int = 0,
    val collected: Int = 0,
    val complete: Boolean = false,
    val event: WorldEvent = WorldEvent.START
) {
    val count get() = Integer.bitCount(collected)
    val objects get() = level.objects
    val nextLetter get() = level.word.getOrNull(count)?.toString().orEmpty()
    val atObject get() = objects.indexOfFirst { it.cell == player }
    fun isTaken(index: Int) = collected and (1 shl index) != 0
    fun isRiver(cell: WorldCell) = level.kind == WorldKind.BRIDGE && cell.z in 3..(2 + level.required)
    fun canEnter(cell: WorldCell) = cell.x in -3..3 && cell.z in 0..8 &&
        (!isRiver(cell) || (cell.x == 0 && cell.z <= 2 + built))

    fun move(dx: Int, dz: Int): SpatialWorld {
        if (complete || kotlin.math.abs(dx.toLong()) + kotlin.math.abs(dz.toLong()) != 1L) return this
        val next = WorldCell(player.x + dx, player.z + dz)
        return if (canEnter(next)) copy(player = next, event = WorldEvent.WALK)
        else copy(event = WorldEvent.BLOCKED)
    }

    fun interact(): SpatialWorld {
        if (complete) return this
        if (player == level.goal) {
            val ready = when (level.kind) {
                WorldKind.BRIDGE -> built == level.required
                WorldKind.FARM -> count == level.required
                WorldKind.ISLAND -> count == level.word.length
            }
            return if (ready) copy(complete = true, event = WorldEvent.COMPLETE)
            else copy(event = WorldEvent.NEED_MORE)
        }
        return when (level.kind) {
            WorldKind.BRIDGE -> when {
                atObject >= 0 -> copy(cargo = objects[atObject].value, event = WorldEvent.PICKED)
                player == WorldCell(0, 2) && cargo == 0 -> copy(event = WorldEvent.NEED_CARGO)
                player == WorldCell(0, 2) && cargo > level.required - built -> copy(event = WorldEvent.TOO_LONG)
                player == WorldCell(0, 2) -> copy(built = built + cargo, cargo = 0, event = WorldEvent.BUILT)
                else -> copy(event = WorldEvent.NOTHING)
            }
            WorldKind.FARM -> when {
                atObject < 0 || isTaken(atObject) -> copy(event = WorldEvent.NOTHING)
                objects[atObject].value != level.crop -> copy(event = WorldEvent.WRONG_CROP)
                count >= level.required -> copy(event = WorldEvent.BASKET_FULL)
                else -> copy(collected = collected or (1 shl atObject), event = WorldEvent.HARVEST)
            }
            WorldKind.ISLAND -> when {
                atObject < 0 || isTaken(atObject) -> copy(event = WorldEvent.NOTHING)
                objects[atObject].label != nextLetter -> copy(event = WorldEvent.WRONG_LETTER)
                else -> copy(collected = collected or (1 shl atObject), event = WorldEvent.LETTER)
            }
        }
    }

    // Saved state is bounded and validated before any geometry is generated.
    fun snapshot() = intArrayOf(player.x, player.z, built, cargo, collected, if (complete) 1 else 0, event.ordinal)

    companion object {
        fun restore(level: WorldLevel, values: IntArray): SpatialWorld {
            val initial = SpatialWorld(level)
            if (values.size != 7 || values[5] !in 0..1 || values[6] !in WorldEvent.entries.indices) return initial
            val result = SpatialWorld(level, WorldCell(values[0], values[1]), values[2], values[3],
                values[4], values[5] == 1, WorldEvent.entries[values[6]])
            if (!result.canEnter(result.player) || result.built !in 0..level.required ||
                result.cargo !in 0..3 || result.collected !in 0 until (1 shl result.objects.size)) return initial
            val taken = result.objects.filterIndexed { index, _ -> result.isTaken(index) }
            val valid = when (level.kind) {
                WorldKind.BRIDGE -> result.collected == 0 &&
                    (!result.complete || result.built == level.required)
                WorldKind.FARM -> result.built == 0 && result.cargo == 0 &&
                    taken.all { it.value == level.crop } && result.count <= level.required &&
                    (!result.complete || result.count == level.required)
                WorldKind.ISLAND -> result.built == 0 && result.cargo == 0 &&
                    result.count <= level.word.length &&
                    taken.map { it.label }.sorted() == level.word.take(result.count).map { it.toString() }.sorted() &&
                    (!result.complete || result.count == level.word.length)
            }
            if (!valid || (result.complete && result.player != level.goal)) return initial
            return result
        }
    }
}
