package com.rtiqa.mobile.ui.games

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MathStageOneTest {
    @Test fun allAgeGroupsAndLevelsKeepValidOptionsAndMeasuredTelemetry() {
        for (age in AgeGroup.entries) for (difficulty in GameDifficulty.entries) repeat(20) { seed ->
            val questions = AdaptiveGameEngine.generateMathRound(difficulty, age, Random(seed))
            assertEquals(AdaptiveGameEngine.mathQuestionCount(difficulty), questions.size)
            questions.forEach { assertEquals(4, it.options.distinct().size); assertTrue(it.correctAnswer in it.options) }
            val answers = questions.map { it.correctAnswer }.toIntArray()
            val times = LongArray(questions.size) { 900L + it * 100 }
            val round = MathRoundRules.buildSubmission("math-test-$seed", difficulty, age, MathPlayMode.SPEED, questions, answers, times)
            assertEquals(questions.size, round.correctCount)
            assertEquals(times.toList(), round.items.map { it.responseTimeMs })
            val practice = round.copy(recordType = "TRAINING")
            val evaluated = GameScoringEngine.evaluate(practice, 0, 0)
            assertEquals(0, evaluated.coinsEarned)
            assertTrue(evaluated.xpEarned in 0..5)
        }
    }

    @Test fun wrongMathAnswerIsNotCountedTwice() {
        val result = GameScoringEngine.evaluate(GameRoundSubmission("math-test-accuracy", GameType.MATH_SPEED,
            GameDifficulty.MEDIUM, AgeGroup.JUNIORS, 7, 8, 1, 35, 4), 0, 0)
        assertEquals(88, result.accuracyPercent)
    }
}
