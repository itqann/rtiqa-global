package com.rtiqa.core.data.sync

import org.junit.Assert.*
import org.junit.Test

class GameBatchSizeTest {
    @Test fun limitsBothCountAndBytesAndPreservesOrder() {
        val sizes = List(25) { 13_000 } + List(40) { 100 }
        val batches = boundedGameBatches(sizes) { it }
        assertEquals(sizes, batches.flatten())
        assertTrue(batches.all { it.size <= 25 && it.sum() + it.size * 2 + 32 <= 30_000 })
        assertEquals(2, batches.first().size)
        assertTrue(boundedGameBatches(emptyList<Int>()) { it }.isEmpty())
    }
}
