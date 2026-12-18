package com.rtiqa.mobile.ui.games

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MemoryRoundEngineTest {
    @Test fun everyAgeAndLevelHasBalancedContentAndRestorableBoard() {
        for (age in AgeGroup.entries) for (difficulty in GameDifficulty.entries) {
            val state = MemoryRoundState.create(difficulty, age, Random(4))
            assertEquals(LogicAndMemoryBank.memoryPairCount(difficulty) * 2, state.deck.size)
            assertTrue(state.deck.groupingBy { it.pairId }.eachCount().values.all { it == 2 })
            assertEquals(16, LogicAndMemoryBank.memoryConcepts(age).size)
            assertEquals(state, MemoryRoundState.restore(state.snapshot()))
            assertEquals(state, state.tap(0))
        }
    }

    @Test fun wrongMatchLocksBothCardsAndResumePreservesTimeAndBoard() {
        var state = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.KIDS, Random(7)).start()
        val other = state.deck.indices.first { state.deck[it].pairId != state.deck[0].pairId }
        state = state.tap(0).advance(1500)
        assertEquals(state, state.tap(0))
        state = state.tap(other)
        assertEquals(1, state.mistakes)
        assertEquals(0, state.correct)
        assertFalse(state.canTap(1))
        assertEquals(state, MemoryRoundState.restore(state.snapshot()))
        assertTrue(state.advance(699).faceVisible(other))
        state = state.advance(700)
        assertFalse(state.faceVisible(other))
        assertTrue(state.canTap(0))
    }

    @Test fun transcriptIncludesWrongAttemptsAndExactCountsAndDoesNotReuseMatchedCards() {
        var state = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.JUNIORS, Random(19)).start()
        val other = state.deck.indices.first { state.deck[it].pairId != state.deck[0].pairId }
        state = state.tap(0).advance(1000).tap(other).advance(700)
        val pairs = state.deck.indices.groupBy { state.deck[it].pairId }.values
        for (pair in pairs) {
            state = state.tap(pair[0]).advance(1000).tap(pair[1])
            assertEquals(state, state.tap(pair[0]))
        }
        assertTrue(state.completed)
        val submission = state.submission("owner")
        assertEquals(4, submission.correctCount)
        assertEquals(1, submission.mistakesCount)
        assertEquals(5, submission.items.size)
        assertEquals(4, submission.comboPeak)
        assertEquals("VERIFIED_ACHIEVEMENT", submission.recordType)
        assertEquals("owner", submission.expectedOwnerKey)
        assertEquals(80, GameScoringEngine.evaluate(submission, 0, 0).accuracyPercent)
        assertEquals(state, MemoryRoundState.restore(state.snapshot()))
    }

    @Test fun partialPracticeAccuracyCountsAttemptsNotUnseenPairs() {
        val submission = GameRoundSubmission("partial-memory", GameType.MEMORY_MATRIX,
            GameDifficulty.EASY, AgeGroup.KIDS, 1, 4, 1, 30, 1,
            isCompletedNormally = false, recordType = "TRAINING")
        assertEquals(50, GameScoringEngine.evaluate(submission, 0, 0).accuracyPercent)
    }

    @Test fun previewStartsOnlyOnRequestAndUntimedModeCannotEarnVerifiedRewards() {
        val ready = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.KIDS, Random(20))
        assertFalse(ready.faceVisible(0))
        assertEquals(ready, ready.advance(9000))
        val timed = ready.beginPreview()
        assertTrue(timed.faceVisible(0))
        assertEquals(0L, timed.advance(timed.previewMs).previewMs)
        var practice = ready.beginPreview(untimed = true)
        assertEquals(practice, practice.advance(90_000))
        assertEquals(practice, MemoryRoundState.restore(practice.snapshot()))
        practice = practice.start()
        for (pair in practice.deck.indices.groupBy { practice.deck[it].pairId }.values) {
            practice = practice.tap(pair[0]).advance(1000).tap(pair[1])
        }
        assertEquals("TRAINING", practice.submission().recordType)
        assertEquals(0, GameScoringEngine.evaluate(practice.submission(), 0, 0).coinsEarned)
        assertEquals(practice, MemoryRoundState.restore(practice.snapshot()))
    }

    @Test fun timeLimitEndsAsPracticeWithoutFabricatingMatches() {
        val state = MemoryRoundState.create(GameDifficulty.EXPERT, AgeGroup.TEENS_ADULTS).start()
            .advance(MemoryRoundState.MAX_DURATION_MS)
        assertTrue(state.finished)
        assertFalse(state.completed)
        val submission = state.submission()
        assertEquals("TRAINING", submission.recordType)
        assertEquals(0, submission.correctCount)
        assertEquals(7200, submission.durationSeconds)
    }
}
