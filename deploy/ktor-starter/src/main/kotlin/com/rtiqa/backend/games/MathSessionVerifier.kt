package com.rtiqa.backend.games

/** A server-side recount of math telemetry, independent of the client's correctness flags. */
object MathSessionVerifier {
    data class Outcome(val verified: Boolean, val correct: Int, val mistakes: Int, val peak: Int)

    fun evaluate(item: GameSessionSyncItemDto): Outcome {
        var correct = 0; var streak = 0; var peak = 0
        val seen = mutableSetOf<String>()
        var valid = item.items.isNotEmpty() && item.items.size <= item.totalCount
        for (answer in item.items.take(item.totalCount.coerceIn(0, 100))) {
            val expression = MathAnswerVerifier.expected(answer.itemId)
            val unique = seen.add(MathAnswerVerifier.canonical(answer.itemId))
            val parsed = answer.selectedAnswer.trim().toIntOrNull()
            if (expression == null || !unique || parsed == null) valid = false
            if (unique && expression != null && parsed == expression) {
                correct++; streak++; peak = maxOf(peak, streak)
            } else streak = 0
        }
        val mistakes = (minOf(item.items.size, item.totalCount) - correct).coerceAtLeast(0)
        val durationMs = item.durationSeconds.toLong() * 1000L
        val timings = item.items.map { it.responseTimeMs }
        // Older clients recorded a constant 2500 ms. Keep their already-issued rounds compatible;
        // modern clients use measured monotonic times. Neither proves an untampered device.
        val legacy = timings.isNotEmpty() && timings.all { it == 2500L }
        val limitMs = when (item.difficulty) {
            "EASY", "MEDIUM" -> 60_000L
            "HARD", "EXPERT" -> 75_000L
            else -> 0L
        }
        val plausible = durationMs in 3000L..limitMs && durationMs >= item.totalCount * 200L &&
            timings.all { it in 200L..limitMs } && timings.sum() <= limitMs &&
            (legacy || kotlin.math.abs(timings.sum() - durationMs) <= 2000L)
        val verified = item.recordType == "VERIFIED_ACHIEVEMENT" && valid && plausible &&
            item.items.size == item.totalCount && correct == item.correctCount &&
            mistakes == item.mistakesCount && peak == item.comboPeak
        return Outcome(verified, correct, mistakes, peak)
    }
}
