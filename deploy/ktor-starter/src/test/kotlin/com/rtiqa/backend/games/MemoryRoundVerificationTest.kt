package com.rtiqa.backend.games

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class MemoryRoundVerificationTest {
    private fun attempt(a: Int, x: String, b: Int, y: String, correct: Boolean) =
        GameItemTelemetryDto("memory-v1:$a:$x", "memory-v1:$b:$y", correct, 1000)
    private fun valid() = GameSessionSyncItemDto(
        sessionId = "memory-test-001", gameType = "MEMORY_MATRIX", difficulty = "EASY", ageGroup = "KIDS",
        correctCount = 4, totalCount = 4, mistakesCount = 1, durationSeconds = 5, comboPeak = 4,
        items = listOf(
            attempt(0, "sun", 2, "earth", false),
            attempt(0, "sun", 1, "sun", true),
            attempt(2, "earth", 3, "earth", true),
            attempt(4, "tree", 5, "tree", true),
            attempt(6, "water", 7, "water", true)
        )
    )

    @Test fun acceptsOrderedMatchesAndMistakes() {
        val item = valid()
        val verified = GameScoringPolicy.verifySessionTelemetry(item)
        assertTrue(verified.isVerified)
        assertEquals(4, verified.verifiedCorrectCount)
        assertEquals(1, verified.verifiedMistakesCount)
        assertEquals(4, verified.verifiedComboPeak)
        assertEquals(80, GameScoringPolicy.evaluate(item, 0, 0).accuracyPercent)
    }

    @Test fun rejectsReusedSlotsWrongAgeFalseMatchAndInflatedStreak() {
        val item = valid()
        val invalid = listOf(
            item.copy(items = item.items.dropLast(1) + attempt(0, "sun", 1, "sun", true)),
            item.copy(ageGroup = "JUNIORS"),
            item.copy(items = item.items.dropLast(1) + attempt(6, "water", 7, "bee", true)),
            item.copy(comboPeak = 3),
            item.copy(mistakesCount = 0),
            item.copy(items = item.items.map { it.copy(responseTimeMs = 1) }),
            item.copy(items = item.items.dropLast(1) + attempt(6, "water", 6, "water", true)),
            item.copy(items = item.items.map { GameItemTelemetryDto("sun", "sun", true, 1000) })
        )
        invalid.forEach {
            val result = GameScoringPolicy.evaluate(it, 0, 0)
            assertFalse(result.isVerified)
            assertEquals("TRAINING", result.recordType)
            assertEquals(0, result.coinsEarned)
            assertEquals(0, result.xpEarned)
            assertEquals(0, result.verifiedCorrectCount)
        }
    }

    @Test fun partialPracticeAccuracyCountsAttemptsNotUnseenPairs() {
        val partial = valid().copy(correctCount = 1, mistakesCount = 1, comboPeak = 1,
            recordType = "TRAINING", items = valid().items.take(2))
        val result = GameScoringPolicy.evaluate(partial, 0, 0)
        assertEquals(50, result.accuracyPercent)
        assertEquals(2, result.xpEarned)
        assertFalse(result.isVerified)
        val fabricated = partial.copy(correctCount = 4)
        assertEquals(0, GameScoringPolicy.evaluate(fabricated, 0, 0).xpEarned)
    }

    @Test fun enforcesMismatchDelayAndKnownBoardEvenInTraining() {
        val round = valid()
        val rapid = round.copy(items = round.items.mapIndexed { index, item ->
            if (index == 1) item.copy(responseTimeMs = 699) else item
        })
        assertEquals(0, GameScoringPolicy.evaluate(rapid, 0, 0).xpEarned)
        val badTraining = round.copy(recordType = "TRAINING", items = round.items.dropLast(1) +
            attempt(6, "water", 7, "bee", true))
        assertEquals(0, GameScoringPolicy.evaluate(badTraining, 0, 0).xpEarned)
    }

    @Test fun olderClientsRemainUsableAsTraining() {
        val result = GameScoringPolicy.evaluate(valid().copy(items = emptyList()), 0, 0)
        assertFalse(result.isVerified)
        assertEquals(0, result.coinsEarned)
        assertEquals(80, result.accuracyPercent)
    }
}
