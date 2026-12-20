package com.rtiqa.mobile.ui.games.garden

import org.junit.Assert.*
import org.junit.Test

class SpatialWorldTest {
    private fun walk(start: SpatialWorld, x: Int, z: Int): SpatialWorld {
        var state = start
        // BFS finds a real route rather than teleporting through water.
        val target = WorldCell(x, z)
        val queue = ArrayDeque<Pair<WorldCell, List<Pair<Int, Int>>>>()
        val seen = mutableSetOf(start.player)
        queue.add(start.player to emptyList())
        val directions = listOf(-1 to 0, 1 to 0, 0 to 1, 0 to -1)
        while (queue.isNotEmpty()) {
            val (cell, path) = queue.removeFirst()
            if (cell == target) {
                path.forEach { (dx, dz) -> state = state.move(dx, dz) }
                assertEquals(target, state.player)
                return state
            }
            directions.forEach { d ->
                val next = WorldCell(cell.x + d.first, cell.z + d.second)
                if (start.canEnter(next) && seen.add(next)) queue.add(next to (path + d))
            }
        }
        error("No path to $target")
    }

    @Test fun allBridgeStagesRequireExactLengthAndActualCrossing() {
        for (ar in listOf(true, false)) for (n in 1..3) {
            val level = WorldLevel(WorldKind.BRIDGE, n, ar)
            var world = SpatialWorld(level)
            assertEquals(world, world.move(1, 1))
            assertEquals(world, world.move(Int.MIN_VALUE, 0))
            world = walk(world, 0, 2)
            assertEquals(WorldEvent.BLOCKED, world.move(0, 1).event)
            assertEquals(WorldEvent.NEED_CARGO, world.interact().event)
            if (n == 1) {
                world = walk(world, 2, 1).interact()
                world = walk(world, 0, 2).interact()
                assertEquals(WorldEvent.TOO_LONG, world.event)
                assertEquals(0, world.built)
                assertEquals(3, world.cargo)
            }
            // One 2-unit beam, then one or two one-unit beams as required.
            world = walk(world, 0, 1).interact()
            world = walk(world, 0, 2).interact()
            assertEquals(2, world.built)
            while (world.built < level.required) {
                world = walk(world, -2, 1).interact()
                world = walk(world, 0, 2).interact()
            }
            assertEquals(level.required, world.built)
            assertFalse(world.complete)
            assertFalse(world.canEnter(WorldCell(-1, 3)))
            world = walk(world, 0, 8).interact()
            assertTrue(world.complete)
            assertEquals(world, world.interact())
            assertEquals(world, SpatialWorld.restore(level, world.snapshot()))
        }
    }

    @Test fun allFarmOrdersRequireCorrectCropAndExactNumberWithoutDuplicateHarvest() {
        for (ar in listOf(true, false)) for (n in 1..3) {
            val level = WorldLevel(WorldKind.FARM, n, ar)
            var world = SpatialWorld(level)
            world = walk(world, 0, 8).interact()
            assertFalse(world.complete)
            assertEquals(WorldEvent.NEED_MORE, world.event)
            val wrong = world.objects.first { it.value != level.crop }
            world = walk(world, wrong.cell.x, wrong.cell.z).interact()
            assertEquals(WorldEvent.WRONG_CROP, world.event)
            assertEquals(0, world.count)
            val targets = world.objects.filter { it.value == level.crop }
            targets.take(level.required).forEachIndexed { index, crop ->
                world = walk(world, crop.cell.x, crop.cell.z).interact()
                assertEquals(index + 1, world.count)
                assertEquals(index + 1, world.interact().count)
            }
            val extra = targets[level.required]
            world = walk(world, extra.cell.x, extra.cell.z).interact()
            assertEquals(WorldEvent.BASKET_FULL, world.event)
            assertEquals(level.required, world.count)
            assertFalse(world.complete)
            world = walk(world, 0, 8).interact()
            assertTrue(world.complete)
            assertEquals(world, SpatialWorld.restore(level, world.snapshot()))
        }
    }

    @Test fun allIslandsRequireOrderedLettersAndSeparateRepeatedTiles() {
        val ids = mutableSetOf<String>()
        for (ar in listOf(true, false)) for (kind in WorldKind.entries) for (n in 1..3)
            assertTrue(ids.add(WorldLevel(kind, n, ar).id))
        assertEquals(18, ids.size)
        for (ar in listOf(true, false)) for (n in 1..3) {
            val level = WorldLevel(WorldKind.ISLAND, n, ar)
            var world = SpatialWorld(level)
            val wrong = world.objects.first { it.label != world.nextLetter }
            world = walk(world, wrong.cell.x, wrong.cell.z).interact()
            assertEquals(WorldEvent.WRONG_LETTER, world.event)
            assertEquals(0, world.count)
            level.word.forEachIndexed { i, letter ->
                val tile = world.objects.first { it.label == letter.toString() && !world.isTaken(world.objects.indexOf(it)) }
                world = walk(world, tile.cell.x, tile.cell.z).interact()
                assertEquals(i + 1, world.count)
                assertEquals(i + 1, world.interact().count)
                world = SpatialWorld.restore(level, world.snapshot())
            }
            assertFalse(world.complete)
            world = walk(world, 0, 8).interact()
            assertTrue(world.complete)
        }
    }

    @Test fun invalidSnapshotsAreRejectedAndPerspectiveHasRealDepth() {
        val level = WorldLevel(WorldKind.BRIDGE, 1, false)
        val initial = SpatialWorld(level)
        assertEquals(initial, SpatialWorld.restore(level, intArrayOf(0, 8, 0, 0, 0, 1, 0)))
        assertEquals(initial, SpatialWorld.restore(level, intArrayOf(0, 3, 0, 0, 0, 0, 0)))
        assertEquals(initial, SpatialWorld.restore(level, intArrayOf(0, 0, 9, 0, 0, 0, 0)))
        val near = projectWorld(Point3(1f, 0f, 0f), 360f, 280f)
        val far = projectWorld(Point3(1f, 0f, 8f), 360f, 280f)
        val raised = projectWorld(Point3(1f, 1f, 0f), 360f, 280f)
        assertTrue(far.depth > near.depth)
        assertTrue(near.x > far.x)
        assertTrue(raised.y < near.y)
        assertTrue(far.y < near.y)
    }
}
