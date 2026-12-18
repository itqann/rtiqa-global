package com.rtiqa.mobile.ui.games

import java.util.UUID

data class MathDraftKey(val owner: String, val difficulty: GameDifficulty, val ageGroup: AgeGroup) {
    init { require(owner.isNotBlank()) }
}

/** Confirmed answers only; each revision is committed before it becomes visible. */
data class MathRoundCheckpoint(
    val sessionId: String,
    val seed: Int,
    val mode: MathPlayMode,
    val answers: List<Int> = emptyList(),
    val times: List<Long> = emptyList(),
    val index: Int = 0,
    val startedAt: Long,
    val bootCount: Int,
    val ended: Boolean = false,
    val timeoutElapsed: Long = 0L,
    val challengeEligible: Boolean = mode == MathPlayMode.SPEED,
    val revision: Long = 0L
) {
    val feedback: Boolean get() = answers.size == index + 1
    val timed: Boolean get() = mode == MathPlayMode.SPEED && challengeEligible
    val scoringMode: MathPlayMode get() = if (mode == MathPlayMode.SPEED && !challengeEligible) MathPlayMode.PRACTICE else mode

    fun validate(difficulty: GameDifficulty): MathRoundCheckpoint {
        val count = AdaptiveGameEngine.mathQuestionCount(difficulty)
        require(runCatching { UUID.fromString(sessionId).toString() == sessionId }.getOrDefault(false))
        require(revision >= 0 && startedAt >= 0 && bootCount >= -1)
        require(index in 0 until count && answers.size == times.size && answers.size in index..index + 1)
        require(times.all { it in 1..7_200_000L })
        require(!challengeEligible || mode == MathPlayMode.SPEED)
        require(timeoutElapsed in 0..7_200_000L)
        require(ended || timeoutElapsed == 0L)
        require(!ended || answers.size == count || (timed && !feedback && timeoutElapsed > 0L))
        return this
    }

    // elapsedRealtime includes time spent away, but resets on reboot. Unknown/rebooted
    // clocks can never create a renewed competitive timer: keep progress as training.
    fun restore(now: Long, currentBoot: Int): MathRoundCheckpoint {
        if (ended || feedback) {
            if (!ended && timed && (bootCount < 0 || currentBoot != bootCount || now < startedAt)) {
                return copy(challengeEligible = false, bootCount = currentBoot, startedAt = now, revision = revision + 1)
            }
            return this
        }
        if (timed && bootCount >= 0 && currentBoot == bootCount && now >= startedAt) return this
        return copy(challengeEligible = false, bootCount = currentBoot, startedAt = now, revision = revision + 1)
    }

    fun recordAnswer(value: Int, elapsed: Long): MathRoundCheckpoint {
        check(!ended && !feedback)
        return copy(answers = answers + value, times = times + elapsed.coerceIn(1, 7_200_000L), revision = revision + 1)
    }

    fun advance(count: Int, now: Long): MathRoundCheckpoint {
        check(!ended && feedback)
        return if (index == count - 1) copy(ended = true, revision = revision + 1)
        else copy(index = index + 1, startedAt = now, revision = revision + 1)
    }

    fun expire(difficulty: GameDifficulty, elapsed: Long): MathRoundCheckpoint {
        check(timed && !ended && !feedback)
        return copy(ended = true, timeoutElapsed = minOf(elapsed, MathRoundRules.remainingMillis(difficulty, times.toLongArray(), 0)),
            revision = revision + 1)
    }
}
