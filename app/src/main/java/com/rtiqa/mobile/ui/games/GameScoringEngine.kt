package com.rtiqa.mobile.ui.games

import kotlin.math.roundToInt

/**
 * Deterministic, tamper-resistant scoring and fair-play reward engine.
 * Computes verified scores, XP, and coins exclusively from round outcome metrics
 * rather than trusting client-UI asserted reward numbers.
 */
object GameScoringEngine {
    const val DAILY_GAME_XP_CAP = 600
    const val FULL_REWARD_ROUNDS_PER_GAME_PER_DAY = 5
    const val MAX_XP_PER_ROUND = 180
    const val MIN_PLAUSIBLE_DURATION_SECONDS = 3

    data class EvaluatedOutcome(
        val score: Int,
        val maxScore: Int,
        val accuracyPercent: Int,
        val xpEarned: Int,
        val coinsEarned: Int,
        val capReachedToday: Boolean,
        val diminishedRewardApplied: Boolean,
        val isVerified: Boolean = true,
        val recordType: String = "VERIFIED_ACHIEVEMENT"
    )

    fun evaluate(
        submission: GameRoundSubmission,
        todayXpAlreadyEarned: Int,
        todayRoundsForSameGame: Int
    ): EvaluatedOutcome {
        val total = submission.totalCount.coerceAtLeast(1)
        val correct = submission.correctCount.coerceIn(0, total)
        val mistakes = submission.mistakesCount.coerceAtLeast(0)
        val duration = submission.durationSeconds.coerceAtLeast(0)
        val combo = submission.comboPeak.coerceIn(0, total)

        val maxScore = 1000
        if (correct == 0) {
            return EvaluatedOutcome(
                score = 0,
                maxScore = maxScore,
                accuracyPercent = 0,
                xpEarned = 0,
                coinsEarned = 0,
                capReachedToday = todayXpAlreadyEarned >= DAILY_GAME_XP_CAP,
                diminishedRewardApplied = false,
                isVerified = (submission.recordType != "TRAINING"),
                recordType = submission.recordType
            )
        }

        // Accuracy reflects both correct answers and penalty for wasted guesses/mistakes (e.g. memory flips).
        val effectiveAttempts = when (submission.gameType) {
            GameType.MEMORY_MATRIX -> (correct + mistakes).coerceAtLeast(1)
            GameType.MATH_SPEED -> total
            else -> (total + mistakes).coerceAtLeast(total)
        }
        val accuracyRatio = (correct.toFloat() / effectiveAttempts.toFloat()).coerceIn(0f, 1f)
        val accuracyPercent = (accuracyRatio * 100f).roundToInt().coerceIn(0, 100)

        val completionRatio = (correct.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        val comboBonus = ((combo.toFloat() / total.toFloat()) * 150f).roundToInt()
        val timeBonus = if (duration >= MIN_PLAUSIBLE_DURATION_SECONDS && completionRatio >= 0.5f &&
            !(submission.gameType == GameType.MATH_SPEED && submission.recordType == "TRAINING")) {
            // Reasonable pace yields up to 150 bonus points; impossible <3s speed receives 0 speed bonus.
            ((90 - duration).coerceIn(0, 60) * 2.5f).roundToInt()
        } else {
            0
        }

        val rawScore = (completionRatio * 550f + accuracyRatio * 150f + comboBonus + timeBonus)
            .roundToInt()
            .coerceIn(0, maxScore)

        if (submission.recordType == "TRAINING") {
            val trainingXp = if (duration >= MIN_PLAUSIBLE_DURATION_SECONDS) minOf(5, correct * 2) else 0
            val remaining = (DAILY_GAME_XP_CAP - todayXpAlreadyEarned.coerceAtLeast(0)).coerceAtLeast(0)
            return EvaluatedOutcome(
                score = rawScore,
                maxScore = maxScore,
                accuracyPercent = accuracyPercent,
                xpEarned = minOf(trainingXp, remaining),
                coinsEarned = 0,
                capReachedToday = remaining == 0,
                diminishedRewardApplied = false,
                isVerified = false,
                recordType = "TRAINING"
            )
        }

        // Reject unrealistically instantaneous completions (< 3s for multi-item rounds) from earning XP/coins.
        val isPlausibleDuration = duration >= MIN_PLAUSIBLE_DURATION_SECONDS || total <= 1
        if (!isPlausibleDuration) {
            return EvaluatedOutcome(
                score = rawScore,
                maxScore = maxScore,
                accuracyPercent = accuracyPercent,
                xpEarned = 0,
                coinsEarned = 0,
                capReachedToday = todayXpAlreadyEarned >= DAILY_GAME_XP_CAP,
                diminishedRewardApplied = false,
                isVerified = false,
                recordType = "TRAINING"
            )
        }

        // Base XP scales with correct answers, difficulty multiplier, and accuracy.
        val baseXp = correct * submission.difficulty.baseXpPerCorrect * submission.difficulty.xpMultiplier
        val accuracyFactor = 0.65f + (0.35f * accuracyRatio)
        val streakBonus = if (combo >= 3) (combo * 2) else 0
        var computedXp = (baseXp * accuracyFactor + streakBonus)
            .roundToInt()
            .coerceIn(0, MAX_XP_PER_ROUND)

        // Diminishing returns after 5 rounds of the same game on the same UTC day to prevent repetitive farming.
        val diminished = todayRoundsForSameGame >= FULL_REWARD_ROUNDS_PER_GAME_PER_DAY
        if (diminished) {
            computedXp = (computedXp * 0.25f).roundToInt().coerceAtLeast(if (correct > 0) 5 else 0)
        }

        val remainingDailyAllowance = (DAILY_GAME_XP_CAP - todayXpAlreadyEarned.coerceAtLeast(0)).coerceAtLeast(0)
        val cappedXp = computedXp.coerceAtMost(remainingDailyAllowance)
        val capReached = remainingDailyAllowance == 0 || (todayXpAlreadyEarned + cappedXp >= DAILY_GAME_XP_CAP)

        val coinsEarned = when {
            cappedXp <= 0 -> 0
            diminished -> 1
            accuracyPercent >= 85 && completionRatio >= 0.8f -> 8
            completionRatio >= 0.5f -> 5
            else -> 2
        }

        return EvaluatedOutcome(
            score = rawScore,
            maxScore = maxScore,
            accuracyPercent = accuracyPercent,
            xpEarned = cappedXp,
            coinsEarned = coinsEarned,
            capReachedToday = capReached,
            diminishedRewardApplied = diminished,
            isVerified = true,
            recordType = "VERIFIED_ACHIEVEMENT"
        )
    }
}
