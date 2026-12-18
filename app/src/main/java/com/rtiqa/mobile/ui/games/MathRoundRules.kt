package com.rtiqa.mobile.ui.games

import kotlin.random.Random

enum class MathPlayMode { SPEED, PRACTICE, MASTERY }

/** Pure, deterministic math-only rules. UI clocks supply monotonic elapsed time. */
object MathRoundRules {
    fun limitMillis(difficulty: GameDifficulty): Long = when (difficulty) {
        GameDifficulty.EASY, GameDifficulty.MEDIUM -> 60_000L
        GameDifficulty.HARD, GameDifficulty.EXPERT -> 75_000L
    }
    fun elapsedSince(start: Long, now: Long): Long = (now - start).coerceIn(0, 7_200_000L)
    fun activeMillis(times: LongArray, currentElapsed: Long = 0): Long =
        (times.sumOf { it.coerceIn(0, 7_200_000L) } + currentElapsed.coerceIn(0, 7_200_000L)).coerceAtMost(7_200_000L)
    fun remainingMillis(difficulty: GameDifficulty, times: LongArray, currentElapsed: Long): Long =
        (limitMillis(difficulty) - activeMillis(times, currentElapsed)).coerceAtLeast(0)
    fun parseAnswer(text: String): Int? = text.trim().map { c ->
        when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); '−' -> '-'; else -> c }
    }.joinToString("").toIntOrNull()

    /** In mastery practice repeat the previous missed skill, never the exact same expression if avoidable.
     * Seed and answer history reproduce the same plan across Android recreation. */
    fun plan(
        base: List<DynamicMathProblem>, mode: MathPlayMode, answers: IntArray, seed: Int,
        generate: (Random) -> DynamicMathProblem
    ): List<DynamicMathProblem> {
        if (mode != MathPlayMode.MASTERY) return base
        val out = mutableListOf<DynamicMathProblem>()
        val used = mutableSetOf<String>()
        for (i in base.indices) {
            val previous = out.lastOrNull()
            val missed = previous != null && answers.getOrNull(i - 1)?.let { it != previous.correctAnswer } == true
            val random = Random(seed xor (i * 104729))
            var selected = base[i]
            if (missed || selected.questionEn in used) {
                var fallback: DynamicMathProblem? = null
                for (attempt in 0 until 64) {
                    val candidate = generate(random)
                    if (candidate.questionEn in used) continue
                    if (fallback == null) fallback = candidate
                    if (!missed || candidate.topicTagEn == previous?.topicTagEn) { fallback = candidate; break }
                }
                if (fallback != null) selected = fallback
            }
            out.add(selected)
            used.add(selected.questionEn)
        }
        return out
    }

    fun buildSubmission(
        sessionId: String, difficulty: GameDifficulty, ageGroup: AgeGroup, mode: MathPlayMode,
        questions: List<DynamicMathProblem>, answers: IntArray, times: LongArray, timeoutElapsed: Long = 0
    ): GameRoundSubmission {
        require(questions.isNotEmpty() && answers.size == times.size && answers.size <= questions.size)
        var correct = 0; var streak = 0; var peak = 0
        val items = answers.mapIndexed { index, answer ->
            val q = questions[index]
            val valid = q.correctAnswer == answer
            if (valid) { correct++; streak++; peak = maxOf(peak, streak) } else streak = 0
            GameItemTelemetry(q.questionEn, answer.toString(), valid, times[index].coerceIn(1, 7_200_000))
        }
        val completed = answers.size == questions.size
        val duration = ((activeMillis(times, timeoutElapsed) + 999) / 1000).toInt().coerceAtLeast(1)
        val plausible = duration >= 3 && times.all { it >= 200L } && items.map { it.itemId }.distinct().size == items.size
        val candidate = mode == MathPlayMode.SPEED && completed && plausible && activeMillis(times) <= limitMillis(difficulty)
        return GameRoundSubmission(sessionId, GameType.MATH_SPEED, difficulty, ageGroup, correct,
            questions.size, answers.size - correct, duration, peak, completed,
            if (candidate) "VERIFIED_ACHIEVEMENT" else "TRAINING", items)
    }
}
