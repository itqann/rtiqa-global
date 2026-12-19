package com.rtiqa.backend.games

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class MathStageOneTest {
    @Test fun supportedEquationFormsAreVerified() {
        val cases = mapOf("4 × ? = 20" to 5, "3x + 5 = 20 → x = ?" to 5,
            "3x - 20 = -8 → x = ?" to 4, "(x ÷ 3) + 4 = 10 → x = ?" to 18,
            "(14 × 11) - 10 = ?" to 144, "3² + 4 + 5 = ?" to 18,
            "√64 + 5 = ?" to 13, "25% of 80 = ?" to 20)
        cases.forEach { (expression, answer) ->
            assertTrue(GameScoringPolicy.verifyMathProblem(expression, answer.toString()))
            assertFalse(GameScoringPolicy.verifyMathProblem(expression, (answer+1).toString()))
        }
        assertFalse(GameScoringPolicy.verifyMathProblem("12", "1"))
        assertFalse(GameScoringPolicy.verifyMathProblem("7/2", "3"))
    }

    @Test fun serverRecountsMathAndRejectsDuplicateExpressions() {
        val item = GameSessionSyncItemDto("math-test-001", "MATH_SPEED", "EASY", correctCount=2, totalCount=3,
            mistakesCount=1, durationSeconds=9, comboPeak=2, items=listOf(
                GameItemTelemetryDto("2+2=?", "4", false, 3000),
                GameItemTelemetryDto("3+3=?", "6", false, 3000),
                GameItemTelemetryDto("4+4=?", "9", true, 3000)))
        val result = GameScoringPolicy.evaluate(item, 0, 0)
        assertTrue(result.isVerified)
        assertEquals(67, result.accuracyPercent)
        val duplicate = GameScoringPolicy.evaluate(item.copy(items=List(3){item.items.first()}),0,0)
        assertFalse(duplicate.isVerified)
        assertEquals(0, duplicate.coinsEarned)
    }
    @Test fun expiredTimedRoundCannotEarnVerifiedRewards() {
        val round = GameSessionSyncItemDto("math-timeout-001", "MATH_SPEED", "EASY",
            correctCount = 3, totalCount = 3, mistakesCount = 0, durationSeconds = 61, comboPeak = 3,
            items = listOf(
                GameItemTelemetryDto("2+2=?", "4", true, 20000),
                GameItemTelemetryDto("3+3=?", "6", true, 20000),
                GameItemTelemetryDto("4+4=?", "8", true, 21000)))
        val result = GameScoringPolicy.evaluate(round, 0, 0)
        assertFalse(result.isVerified)
        assertEquals("TRAINING", result.recordType)
        assertEquals(0, result.coinsEarned)
        val legacyExpired = GameScoringPolicy.evaluate(round.copy(items = round.items.map { it.copy(responseTimeMs = 2500L) }),0,0)
        assertFalse(legacyExpired.isVerified)
        val valid = round.copy(durationSeconds=60,items=round.items.map { it.copy(responseTimeMs=20000L) })
        assertTrue(GameScoringPolicy.evaluate(valid,0,0).isVerified)
    }

}
