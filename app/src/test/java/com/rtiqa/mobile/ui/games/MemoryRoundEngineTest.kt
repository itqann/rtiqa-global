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

    @Test fun previewRemainderAndMismatchDeadlineSurviveRecreation() {
        val ready = MemoryRoundState.create(GameDifficulty.HARD, AgeGroup.JUNIORS, Random(17))
        var state = ready.beginPreview().advance(ready.previewDurationMs + 135)
        assertEquals(135L, state.elapsedMs)
        val different = state.deck.indices.first { state.deck[it].pairId != state.deck[0].pairId }
        state = state.tap(0).tap(different).advance(380)
        assertEquals(320L, state.mismatchMs)
        assertEquals(state, MemoryRoundState.restore(state.snapshot()))
        assertNull(MemoryRoundState.restore(state.copy(mismatchMs = 1).snapshot()))
        assertNull(MemoryRoundState.restore(state.copy(first = -1, second = -1, mismatchMs = 0).snapshot()))
        assertNull(MemoryRoundState.restore(ready.copy(previewMs = 12_000).snapshot()))
        assertTrue(state.advance(320).canTap(0))
    }

    @Test fun oneHundredWrongAttemptsStopExactlyOnceWithoutRewards() {
        var state = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.KIDS, Random(31)).start()
        val different = state.deck.indices.first { state.deck[it].pairId != state.deck[0].pairId }
        repeat(MemoryRoundState.MAX_ATTEMPTS) {
            state = state.tap(0).tap(different).advance(700)
        }
        assertTrue(state.finished)
        assertFalse(state.completed)
        assertEquals(100, state.attempts.size)
        assertEquals(state, state.tap(0).advance(1000))
        assertEquals(state, MemoryRoundState.restore(state.snapshot()))
        val submission = state.submission()
        assertEquals("TRAINING", submission.recordType)
        assertEquals(0, GameScoringEngine.evaluate(submission, 0, 0).xpEarned)
    }

    @Test fun sevenAttemptsExplainTheFourPairScoreAndPreserveTheFinalFact() {
        var state = MemoryRoundState.create(GameDifficulty.EASY, AgeGroup.JUNIORS, Random(25)).start()
        val pairs = state.deck.indices.groupBy { state.deck[it].pairId }.values.toList()
        fun play(first: Int, second: Int, ms: Long = 3000) {
            state = state.advance(ms).tap(first).tap(second)
        }
        play(pairs[0][0], pairs[1][0], 4000)
        play(pairs[0][0], pairs[0][1])
        play(pairs[1][0], pairs[1][1])
        repeat(2) { play(pairs[2][0], pairs[3][0]) }
        play(pairs[2][0], pairs[2][1])
        play(pairs[3][0], pairs[3][1])
        val result = GameScoringEngine.evaluate(state.submission(), 0, 0)
        assertEquals(22, state.durationSeconds)
        assertEquals(7, state.attempts.size)
        assertEquals(4, state.correct)
        assertEquals(2, state.comboPeak)
        assertEquals(57, result.accuracyPercent)
        assertEquals(861, result.score)
        assertEquals(41, result.xpEarned)
        assertEquals(5, result.coinsEarned)
        assertEquals(4, state.learnedConcepts.size)
        assertEquals(state.deck[pairs.last()[0]], state.learnedConcepts.last())
    }

    @Test fun allAgeAndLevelCombinationsCanBeFinishedRestoredAndReviewedInBothLanguages() {
        for (age in AgeGroup.entries) for (level in GameDifficulty.entries) {
            var state = MemoryRoundState.create(level, age, Random(24)).start()
            val pairs = state.deck.indices.groupBy { state.deck[it].pairId }.values
            for (pair in pairs) {
                state = checkNotNull(MemoryRoundState.restore(state.tap(pair[0]).snapshot()))
                state = state.advance(1100).tap(pair[1])
            }
            assertTrue(state.completed)
            assertEquals(state, MemoryRoundState.restore(state.snapshot()))
            assertEquals(state.pairCount, state.learnedConcepts.distinctBy { it.pairId }.size)
            assertTrue(state.learnedConcepts.all { it.factAr.isNotBlank() && it.factEn.isNotBlank() })
            assertEquals(100, GameScoringEngine.evaluate(state.submission(), 0, 0).accuracyPercent)
        }
    }
}
