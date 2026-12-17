package com.rtiqa.mobile.ui.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GamesEngineAndBankTest {

    @Test
    fun `scoring engine awards zero XP and zero coins when zero answers are correct`() {
        val outcome = GameScoringEngine.evaluate(
            submission = GameRoundSubmission(
                sessionId = "s-zero",
                gameType = GameType.MATH_SPEED,
                difficulty = GameDifficulty.EXPERT,
                ageGroup = AgeGroup.TEENS_ADULTS,
                correctCount = 0,
                totalCount = 10,
                mistakesCount = 4,
                durationSeconds = 35,
                comboPeak = 0
            ),
            todayXpAlreadyEarned = 0,
            todayRoundsForSameGame = 0
        )

        assertEquals(0, outcome.score)
        assertEquals(0, outcome.accuracyPercent)
        assertEquals(0, outcome.xpEarned)
        assertEquals(0, outcome.coinsEarned)
    }

    @Test
    fun `scoring engine blocks XP farming on implausibly fast completions under 3 seconds`() {
        val outcome = GameScoringEngine.evaluate(
            submission = GameRoundSubmission(
                sessionId = "s-fast",
                gameType = GameType.SCIENCE_TRIVIA,
                difficulty = GameDifficulty.HARD,
                ageGroup = AgeGroup.JUNIORS,
                correctCount = 5,
                totalCount = 5,
                mistakesCount = 0,
                durationSeconds = 1,
                comboPeak = 5
            ),
            todayXpAlreadyEarned = 0,
            todayRoundsForSameGame = 0
        )

        assertEquals(0, outcome.xpEarned)
        assertEquals(0, outcome.coinsEarned)
    }

    @Test
    fun `scoring engine scales with difficulty and applies diminishing returns and daily cap`() {
        val baseSubmission = GameRoundSubmission(
            sessionId = "s-easy",
            gameType = GameType.LOGIC_PUZZLE,
            difficulty = GameDifficulty.EASY,
            ageGroup = AgeGroup.JUNIORS,
            correctCount = 5,
            totalCount = 5,
            mistakesCount = 0,
            durationSeconds = 25,
            comboPeak = 5
        )
        val easy = GameScoringEngine.evaluate(baseSubmission, todayXpAlreadyEarned = 0, todayRoundsForSameGame = 0)
        val hard = GameScoringEngine.evaluate(
            baseSubmission.copy(difficulty = GameDifficulty.HARD),
            todayXpAlreadyEarned = 0,
            todayRoundsForSameGame = 0
        )
        assertTrue("Hard difficulty should yield more XP than Easy", hard.xpEarned > easy.xpEarned)
        assertFalse(hard.diminishedRewardApplied)
        assertFalse(hard.capReachedToday)

        val diminished = GameScoringEngine.evaluate(
            baseSubmission.copy(difficulty = GameDifficulty.HARD),
            todayXpAlreadyEarned = 200,
            todayRoundsForSameGame = GameScoringEngine.FULL_REWARD_ROUNDS_PER_GAME_PER_DAY
        )
        assertTrue(diminished.diminishedRewardApplied)
        assertTrue(diminished.xpEarned < hard.xpEarned)
        assertEquals(1, diminished.coinsEarned)

        val nearCap = GameScoringEngine.evaluate(
            baseSubmission.copy(difficulty = GameDifficulty.HARD),
            todayXpAlreadyEarned = GameScoringEngine.DAILY_GAME_XP_CAP - 10,
            todayRoundsForSameGame = 0
        )
        assertEquals(10, nearCap.xpEarned)
        assertTrue(nearCap.capReachedToday)

        val atCap = GameScoringEngine.evaluate(
            baseSubmission.copy(difficulty = GameDifficulty.HARD),
            todayXpAlreadyEarned = GameScoringEngine.DAILY_GAME_XP_CAP,
            todayRoundsForSameGame = 0
        )
        assertEquals(0, atCap.xpEarned)
        assertEquals(0, atCap.coinsEarned)
        assertTrue(atCap.capReachedToday)
    }

    @Test
    fun `adaptive math generator produces valid distinct options across all age groups and difficulties`() {
        val random = Random(42)
        for (age in AgeGroup.entries) {
            for (diff in GameDifficulty.entries) {
                val round = AdaptiveGameEngine.generateMathRound(diff, age, random)
                val expectedCount = AdaptiveGameEngine.mathQuestionCount(diff)
                assertEquals("Unexpected problem count for $age / $diff", expectedCount, round.size)

                for (problem in round) {
                    assertTrue(problem.questionAr.isNotBlank())
                    assertTrue(problem.questionEn.isNotBlank())
                    assertTrue(problem.explanationAr.isNotBlank())
                    assertTrue(problem.explanationEn.isNotBlank())
                    assertEquals(4, problem.options.size)
                    assertEquals("Options must be distinct for ${problem.questionEn}", 4, problem.options.toSet().size)
                    assertTrue("Options must contain correctAnswer for ${problem.questionEn}", problem.correctAnswer in problem.options)
                    assertTrue("Options must be non-negative", problem.options.all { it >= 0 })
                }
            }
        }
    }

    @Test
    fun `adaptive performance engine recommends unplayed domain first and adapts difficulty`() {
        val emptyProfile = AdaptiveGameEngine.analyzePerformance(emptyList())
        assertEquals(0, emptyProfile.totalGamesPlayed)
        assertEquals(GameDifficulty.EASY, emptyProfile.recommendedDifficulty)

        val playedOnlyMath = listOf(
            GameScoreRecord(
                sessionId = "1",
                gameType = GameType.MATH_SPEED,
                difficulty = GameDifficulty.MEDIUM,
                score = 880,
                accuracyPercent = 95,
                xpEarned = 90
            )
        )
        val recNext = AdaptiveGameEngine.analyzePerformance(
            recentScores = playedOnlyMath,
            statsByGame = mapOf(GameType.MATH_SPEED to GameDomainStats(bestScore = 880, gamesPlayed = 1))
        )
        assertNotEquals(GameType.MATH_SPEED, recNext.recommendedGame)
        assertEquals(GameDifficulty.HARD, recNext.recommendedDifficulty)
    }

    @Test
    fun `memory concept sets are balanced even pairs with rich facts for every tier`() {
        val random = Random(99)
        for (age in AgeGroup.entries) {
            for (diff in GameDifficulty.entries) {
                val pairs = LogicAndMemoryBank.getMemoryPairs(diff, age, random)
                val cols = LogicAndMemoryBank.memoryGridColumns(diff)
                val totalCards = pairs.size * 2
                assertEquals(LogicAndMemoryBank.memoryPairCount(diff), pairs.size)
                assertEquals("Grid must have zero orphan cards", 0, totalCards % cols)
                assertEquals("Pairs must be unique", pairs.size, pairs.map { it.pairId }.toSet().size)
                assertTrue(pairs.all { it.labelAr.isNotBlank() && it.labelEn.isNotBlank() && it.factAr.isNotBlank() && it.factEn.isNotBlank() })
            }
        }
    }

    @Test
    fun `all logic puzzles have valid bounds, bilingual text, hints, and dynamically shuffled rounds`() {
        for (puzzle in LogicAndMemoryBank.logicPuzzles) {
            assertEquals(4, puzzle.optionsAr.size)
            assertEquals(4, puzzle.optionsEn.size)
            assertTrue(puzzle.correctOptionIndex in puzzle.optionsAr.indices)
            assertTrue(puzzle.hintAr.isNotBlank() && puzzle.hintEn.isNotBlank())
            assertTrue(puzzle.explanationAr.isNotBlank() && puzzle.explanationEn.isNotBlank())
        }

        val random = Random(7)
        for (age in AgeGroup.entries) {
            for (diff in GameDifficulty.entries) {
                val round = LogicAndMemoryBank.getLogicRound(diff, age, random)
                assertEquals(5, round.size)
                assertTrue(round.all { it.correctIndex in 0..3 && it.optionsAr.size == 4 && it.optionsEn.size == 4 })
            }
        }
    }

    @Test
    fun `word scramble preserves exact character multiset and never returns unscrambled word`() {
        val random = Random(123)
        for (entry in WordAndScienceBank.wordEntries) {
            assertEquals(3, entry.distractorsAr.size)
            assertEquals(3, entry.distractorsEn.size)
            assertFalse(entry.wordAr in entry.distractorsAr)
            assertFalse(entry.wordEn in entry.distractorsEn)

            val scrambledAr = WordAndScienceBank.scrambleWord(entry.wordAr, random)
            val scrambledEn = WordAndScienceBank.scrambleWord(entry.wordEn, random)

            assertNotEquals("Arabic word must be scrambled: ${entry.wordAr}", entry.wordAr, scrambledAr)
            assertNotEquals("English word must be scrambled: ${entry.wordEn}", entry.wordEn, scrambledEn)
            assertEquals(
                "Arabic character multiset mismatch for ${entry.wordAr}",
                entry.wordAr.toCharArray().sorted(),
                scrambledAr.toCharArray().sorted()
            )
            assertEquals(
                "English character multiset mismatch for ${entry.wordEn}",
                entry.wordEn.toCharArray().sorted(),
                scrambledEn.toCharArray().sorted()
            )
        }
    }

    @Test
    fun `science bank questions are valid and dynamically shuffle answer indices`() {
        for (q in WordAndScienceBank.scienceQuestions) {
            assertEquals(3, q.distractorsAr.size)
            assertEquals(3, q.distractorsEn.size)
            assertFalse(q.correctAr in q.distractorsAr)
            assertFalse(q.correctEn in q.distractorsEn)
            assertTrue(q.explanationAr.isNotBlank() && q.explanationEn.isNotBlank())
        }

        val observedIndices = mutableSetOf<Int>()
        val random = Random(55)
        repeat(6) {
            val round = WordAndScienceBank.getScienceRound(GameDifficulty.MEDIUM, AgeGroup.JUNIORS, random)
            assertEquals(5, round.size)
            round.forEach { q ->
                assertEquals(4, q.optionsAr.size)
                assertEquals(4, q.optionsEn.size)
                assertTrue(q.correctIndex in 0..3)
                observedIndices.add(q.correctIndex)
            }
        }
        assertTrue("Science answer indices must shuffle across positions, found: $observedIndices", observedIndices.size >= 2)
    }
}
