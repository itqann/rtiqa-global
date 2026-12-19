package com.rtiqa.mobile.ui.games.garden

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class GardenRoundTest {
    @Test
    fun bothAlphabetsHaveMatchingIllustratedInitials() {
        val ar = Track.ARABIC.lessons
        val en = Track.ENGLISH.lessons
        assertEquals("ابتثجحخدذرزسشصضطظعغفقكلمنهوي", ar.joinToString("") { it.symbol })
        assertEquals(('A'..'Z').map { it.toString() }, en.map { it.symbol })
        (ar + en).forEach {
            assertTrue(it.word.startsWith(it.alternate))
            assertTrue(it.picture.isNotBlank() && it.name.isNotBlank())
        }
        en.forEach { assertEquals(it.symbol.lowercase(), it.alternate) }
        assertEquals(28, ar.map { it.name }.distinct().size)
    }

    @Test
    fun allNumbersHaveBothDigitFormsAndNames() {
        val cards = Track.NUMBERS.lessons
        assertEquals(21, cards.size)
        cards.forEachIndexed { i, lesson ->
            assertEquals(i.toString(), lesson.symbol)
            assertEquals(i, lesson.alternate.map { it - '٠' }.fold(0) { n, digit -> n * 10 + digit })
            assertTrue(lesson.arabicWord != lesson.word)
        }
        assertEquals("١٢٣", 123.digits(true))
        assertEquals("٢٠", cards.last().alternate)
        assertEquals("صِفْر", cards.first().arabicWord)
    }

    @Test
    fun eachPracticeCardHasThreeDistinctOptionsAndOneAnswer() {
        val allIds = mutableSetOf<String>()
        for (track in Track.entries) for (target in track.lessons.indices) {
            assertTrue(allIds.add(track.id(target)))
            repeat(50) { seed ->
                val round = GardenRound.start(track, emptySet(), target, seed)
                assertEquals(target, round.target)
                assertEquals(3, round.options.toSet().size)
                assertTrue(round.options.all { it in track.lessons.indices })
                assertEquals(1, round.options.count { round.answer(it).solved })
                assertEquals(round.options, round.copy().options)
            }
        }
        assertEquals(75, allIds.size)
    }

    @Test
    fun retryAndRepeatedTapsCannotSkipQuestionsOrDuplicateFlowers() {
        val first = GardenRound.start(Track.ARABIC, emptySet(), seed = 17)
        val other = first.options.first { it != first.target }
        assertSame(first, first.answer(-1))
        assertSame(first, first.answer(100))
        assertSame(first, first.next())
        assertSame(first, first.pick(0))
        val retry = first.answer(other)
        assertTrue(retry.isWrong(other))
        assertEquals(0, retry.flowers)
        assertSame(retry, retry.answer(other))
        assertSame(retry, retry.next())
        val solved = retry.answer(first.target)
        assertEquals(1, solved.flowers)
        assertSame(solved, solved.answer(first.target))
        assertSame(solved, solved.answer(other))
        val next = solved.next()
        assertEquals(1, next.position)
        assertEquals(1, next.flowers)
        assertFalse(next.solved)
        assertEquals(0, next.wrong)
    }

    @Test
    fun tapEachFruitOnlyOnceIncludingZeroAndTwenty() {
        for (number in 0..20) {
            var round = GardenRound.start(Track.NUMBERS, emptySet(), number)
            assertSame(round, round.pick(-1))
            assertSame(round, round.pick(number))
            for (i in 0 until number) {
                round = round.pick(i)
                assertSame(round, round.pick(i))
            }
            assertEquals(number, round.counted)
            val solved = round.answer(number)
            assertTrue(solved.solved)
            if (number < 20) assertEquals(0, solved.next().counted)
            else assertSame(solved, solved.next())
        }
    }

    @Test
    fun shortRoundsCoverEveryCardBeforeReviewAndResumeAtFirstGap() {
        for (track in Track.entries) {
            val learned = mutableSetOf<String>()
            while (learned.size < track.lessons.size) {
                var round = GardenRound.start(track, learned)
                assertTrue(round.order.size in 1..5)
                for (i in round.order.indices) {
                    round = round.answer(round.target)
                    assertEquals(i + 1, round.flowers)
                    assertTrue(learned.add(track.id(round.target)))
                    if (!round.last) round = round.next()
                }
                assertSame(round, round.next())
            }
            val review = GardenRound.start(track, learned)
            assertEquals(5, review.order.distinct().size)
            learned.remove(track.id(2))
            assertEquals(listOf(2), GardenRound.start(track, learned).order)
        }
    }

    @Test
    fun sketchRestoresAndUndoesAnEntireStrokeIncludingDots() {
        val ink = SketchInk()
        ink.add(Offset(.5f, .4f), 2)
        val dot = ink.snapshot()
        ink.add(Offset(-1f, 2f), 1)
        ink.add(Offset(.2f, .3f))
        val restored = SketchInk(ink.snapshot())
        assertArrayEquals(ink.snapshot(), restored.snapshot())
        restored.undo()
        assertArrayEquals(dot, restored.snapshot())
        restored.undo()
        restored.undo()
        assertTrue(restored.empty)
    }

    @Test
    fun longDrawingsStayBoundedAndCanBeCleared() {
        val ink = SketchInk()
        repeat(10000) { ink.add(Offset.Zero, 0) }
        assertTrue(ink.full)
        assertTrue(ink.snapshot().size <= 8192)
        ink.clear()
        assertFalse(ink.full)
        assertTrue(ink.empty)
    }
}
