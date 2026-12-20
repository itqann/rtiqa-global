package com.rtiqa.mobile.ui.games.garden

import org.junit.Assert.*
import org.junit.Test

class JourneyTest {
    @Test fun allTasksHaveStableUniqueKeysAndPlayableChoices() {
        val ids = mutableSetOf<String>()
        for (ar in listOf(true, false)) {
            val chapters = journey(ar)
            assertEquals(8, chapters.size)
            assertEquals(if (ar) 245 else 261, chapters.sumOf { it.missions.size })
            chapters.forEach { chapter ->
                chapter.missions.forEach { task ->
                    assertTrue(ids.add(task.id))
                    assertTrue(task.answer.isNotBlank())
                    if (task.kind !in listOf(Challenge.TRACE, Challenge.WRITE)) task.parts.forEachIndexed { index, part ->
                        val choices = task.choices(index)
                        assertEquals(3, choices.distinct().size)
                        assertEquals(1, choices.count { it == part })
                        assertEquals(choices, task.choices(index))
                        assertEquals(1, task.choices(index, attempt = 1).count { it == part })
                    }
                }
                assertEquals(1, chapter.resume(setOf(chapter.missions.first().id)))
                assertEquals(0, chapter.resume(chapter.missions.map { it.id }.toSet()))
            }
            // Interface translation must not reset or change the content progression.
            assertEquals(chapters.flatMap { it.missions.map(Mission::id) },
                journey(ar, !ar).flatMap { it.missions.map(Mission::id) })
            assertEquals((0..20).toSet(), chapters.first { it.id == "count" }.missions.map { it.quantity }.toSet())
            chapters.first { it.id == "market" }.missions.forEachIndexed { i, task ->
                val x = i / 2 + 1
                val delta = (x + 1) / 2
                assertEquals((if (i % 2 == 0) x + delta else x - delta).digits(ar), task.answer)
                assertEquals(x, task.quantity)
                assertEquals(delta, task.addend)
            }
        }
    }

    @Test fun discoveryContentKeepsLanguageAndPatternRulesConsistent() {
        for (ar in listOf(true, false)) {
            val chapters = journey(ar, !ar).associateBy { it.id }
            val sounds = chapters.getValue("sounds").missions
            assertEquals(16, sounds.size)
            assertEquals(16, sounds.map { it.answer }.distinct().size)
            assertTrue(sounds.all { it.kind == Challenge.LISTEN && it.picture == "🎧" && it.speech.isNotBlank() })
            assertEquals("🐱", sounds.first().answer)
            val signs = chapters.getValue("city").missions
            assertEquals(12, signs.size)
            assertTrue(signs.all { it.kind == Challenge.SIGN && it.directions.isNotBlank() })
            assertEquals(if (ar) "مكتبة" else "Library", signs.first().answer)
            val patterns = chapters.getValue("workshop").missions
            assertEquals(12, patterns.size)
            patterns.forEach { task ->
                assertEquals(Challenge.PATTERN, task.kind)
                assertEquals(task.parts + task.parts, task.patternPrefix)
                assertTrue(task.parts.distinct().size > 1)
                assertEquals(task.parts.joinToString(" "), task.answer)
            }
        }
    }

    @Test fun writingChecksRealInputWithoutStrippingMeaningfulLetters() {
        val english = journey(false).first { it.id == "words" }.missions
        val spelling = english.first { it.kind == Challenge.SPELL && it.answer == "ice cream" }
        assertTrue(" " in spelling.parts)
        val write = english.first { it.kind == Challenge.WRITE && it.answer == "ice cream" }
        assertTrue(write.acceptsWriting(" ICE  CREAM "))
        assertFalse(write.acceptsWriting("icecream"))
        assertFalse(write.acceptsWriting("ice"))
        val arabic = journey(true).first { it.id == "words" }.missions.first { it.kind == Challenge.WRITE }
        assertTrue(arabic.acceptsWriting("أَرْنَب"))
        assertFalse(arabic.acceptsWriting("ارنب"))
        assertFalse(arabic.acceptsWriting(""))
    }

    @Test fun inkCannotBeEmptyOrCoverTheWholeBoard() {
        val body = BooleanArray(TRACE_SIDE * TRACE_SIDE) { it % TRACE_SIDE == 24 && it / TRACE_SIDE in 8..32 }
        val target = body.copyOf().apply {
            this[39 * TRACE_SIDE + 24] = true
            this[39 * TRACE_SIDE + 25] = true
        }
        assertTrue(traceAccepted(target, target))
        assertFalse(traceAccepted(target, body))
        assertFalse(traceAccepted(target, BooleanArray(target.size)))
        assertFalse(traceAccepted(target, BooleanArray(target.size) { true }))
        assertFalse(traceAccepted(target, BooleanArray(target.size) { it % TRACE_SIDE == 40 }))
    }
}
