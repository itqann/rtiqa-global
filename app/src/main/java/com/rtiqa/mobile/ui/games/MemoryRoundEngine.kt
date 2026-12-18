package com.rtiqa.mobile.ui.games

import java.util.UUID
import kotlin.random.Random

/**
 * A round is an immutable state machine. The same state drives rendering, saved-state recovery
 * and the ordered attempt transcript sent through the existing game sync contract.
 */
internal data class MemoryAttempt(val first: Int, val second: Int, val atMs: Long)

internal data class MemoryRoundState(
    val sessionId: String,
    val difficulty: GameDifficulty,
    val ageGroup: AgeGroup,
    val deck: List<MemoryConceptPair>,
    val previewMs: Long,
    val elapsedMs: Long = 0,
    val first: Int = -1,
    val second: Int = -1,
    val mismatchMs: Long = 0,
    val attempts: List<MemoryAttempt> = emptyList(),
    val previewPending: Boolean = true,
    val untimedPreview: Boolean = false
) {
    val previewDurationMs: Long get() = previewDuration(difficulty, ageGroup)
    val pairCount: Int get() = deck.size / 2
    fun isMatch(attempt: MemoryAttempt): Boolean =
        deck[attempt.first].pairId == deck[attempt.second].pairId
    val matched: Set<Int> by lazy(LazyThreadSafetyMode.NONE) {
        attempts.filter(::isMatch).flatMap { listOf(it.first, it.second) }.toSet()
    }
    val correct: Int get() = matched.size / 2
    val mistakes: Int get() = attempts.size - correct
    val streak: Int get() = attempts.asReversed().takeWhile(::isMatch).size
    val comboPeak: Int get() {
        var run = 0
        var peak = 0
        for (attempt in attempts) {
            run = if (isMatch(attempt)) run + 1 else 0
            peak = maxOf(peak, run)
        }
        return peak
    }
    val completed: Boolean get() = correct == pairCount
    val finished: Boolean get() = completed || attempts.size >= MAX_ATTEMPTS || elapsedMs >= MAX_DURATION_MS
    val latestConcept: MemoryConceptPair? get() = attempts.lastOrNull(::isMatch)?.let { deck[it.first] }
    val learnedConcepts: List<MemoryConceptPair> get() =
        attempts.filter(::isMatch).map { deck[it.first] }
    val durationSeconds: Int get() = ((elapsedMs + 999) / 1000).toInt().coerceAtLeast(1)
    fun faceVisible(index: Int): Boolean = (!previewPending && previewMs > 0) || index == first || index == second || index in matched
    fun canTap(index: Int): Boolean = index in deck.indices && previewMs == 0L && !finished &&
        mismatchMs == 0L && index != first && index !in matched

    fun beginPreview(untimed: Boolean = false): MemoryRoundState =
        if (previewPending) copy(previewPending = false, untimedPreview = untimed) else this

    fun start(): MemoryRoundState =
        if (previewMs > 0) copy(previewMs = 0, previewPending = false) else this

    fun advance(deltaMs: Long): MemoryRoundState {
        if (finished || deltaMs <= 0) return this
        if (previewMs > 0) {
            if (previewPending || untimedPreview) return this
            if (deltaMs < previewMs) return copy(previewMs = previewMs - deltaMs)
            return start().advance(deltaMs - previewMs)
        }
        val nextElapsed = (elapsedMs + deltaMs.coerceAtMost(MAX_DURATION_MS)).coerceAtMost(MAX_DURATION_MS)
        val nextMismatch = (mismatchMs - deltaMs).coerceAtLeast(0)
        return if (mismatchMs > 0 && nextMismatch == 0L) {
            copy(elapsedMs = nextElapsed, mismatchMs = 0, first = -1, second = -1)
        } else copy(elapsedMs = nextElapsed, mismatchMs = nextMismatch)
    }

    fun tap(index: Int): MemoryRoundState {
        if (!canTap(index)) return this
        if (first < 0) return copy(first = index)
        val attempt = MemoryAttempt(first, index, elapsedMs)
        val updated = attempts + attempt
        return if (isMatch(attempt)) copy(first = -1, second = -1, attempts = updated)
        else copy(second = index, mismatchMs = MISMATCH_MS, attempts = updated)
    }

    fun submission(ownerKey: String? = null): GameRoundSubmission {
        check(finished)
        var previous = 0L
        val telemetry = attempts.map { attempt ->
            val elapsed = attempt.atMs - previous
            previous = attempt.atMs
            GameItemTelemetry(
                itemId = "memory-v1:${attempt.first}:${deck[attempt.first].pairId}",
                selectedAnswer = "memory-v1:${attempt.second}:${deck[attempt.second].pairId}",
                isCorrect = isMatch(attempt),
                responseTimeMs = elapsed
            )
        }
        val plausible = elapsedMs >= 3000 && elapsedMs >= attempts.size * 200L
        return GameRoundSubmission(
            sessionId, GameType.MEMORY_MATRIX, difficulty, ageGroup,
            correct, pairCount, mistakes, durationSeconds, comboPeak,
            isCompletedNormally = completed,
            recordType = if (completed && plausible && !untimedPreview) "VERIFIED_ACHIEVEMENT" else "TRAINING",
            items = telemetry,
            expectedOwnerKey = ownerKey
        )
    }

    // Save stable concept identifiers, not translated labels, and the exact order of the cards.
    fun snapshot(): List<String> = listOf(
        sessionId, difficulty.name, ageGroup.name, deck.joinToString(",") { it.pairId },
        previewMs.toString(), elapsedMs.toString(), first.toString(), second.toString(), mismatchMs.toString(),
        attempts.joinToString(";") { "${it.first},${it.second},${it.atMs}" },
        previewPending.toString(), untimedPreview.toString()
    )

    companion object {
        const val MAX_ATTEMPTS = 100
        const val MAX_DURATION_MS = 7_200_000L
        private const val MISMATCH_MS = 700L

        fun create(difficulty: GameDifficulty, ageGroup: AgeGroup, random: Random = Random.Default): MemoryRoundState {
            val pairs = LogicAndMemoryBank.getMemoryPairs(difficulty, ageGroup, random)
            val deck = (pairs + pairs).shuffled(random)
            return MemoryRoundState(UUID.randomUUID().toString(), difficulty, ageGroup, deck, previewDuration(difficulty, ageGroup))
        }

        private fun previewDuration(difficulty: GameDifficulty, ageGroup: AgeGroup): Long =
            (when (ageGroup) {
                AgeGroup.KIDS -> 6
                AgeGroup.JUNIORS -> 4
                AgeGroup.TEENS_ADULTS -> 3
            } + difficulty.ordinal * 2) * 1000L

        fun restore(values: List<String>): MemoryRoundState? = runCatching {
            require(values.size == 10 || values.size == 12)
            require(UUID.fromString(values[0]).toString() == values[0])
            val difficulty = GameDifficulty.valueOf(values[1])
            val age = AgeGroup.valueOf(values[2])
            val concepts = LogicAndMemoryBank.memoryConcepts(age).associateBy { it.pairId }
            val deck = values[3].split(",").map { concepts.getValue(it) }
            require(deck.size == LogicAndMemoryBank.memoryPairCount(difficulty) * 2)
            require(deck.groupingBy { it.pairId }.eachCount().values.all { it == 2 })
            val attempts = if (values[9].isEmpty()) emptyList() else values[9].split(";").map { entry ->
                val parts = entry.split(",")
                require(parts.size == 3)
                MemoryAttempt(parts[0].toInt(), parts[1].toInt(), parts[2].toLong())
            }
            val state = MemoryRoundState(values[0], difficulty, age, deck, values[4].toLong(),
                values[5].toLong(), values[6].toInt(), values[7].toInt(), values[8].toLong(), attempts,
                values.getOrNull(10)?.toBooleanStrict() ?: false, values.getOrNull(11)?.toBooleanStrict() ?: false)
            require(state.previewMs in 0..previewDuration(difficulty, age) && state.elapsedMs in 0..MAX_DURATION_MS)
            require(state.first == -1 || state.first in deck.indices)
            require(state.second == -1 || state.second in deck.indices)
            require(state.mismatchMs in 0..MISMATCH_MS && attempts.size <= MAX_ATTEMPTS)
            require(!state.previewPending || (state.previewMs == previewDuration(difficulty, age) && !state.untimedPreview))
            if (state.previewMs > 0) require(state.elapsedMs == 0L && attempts.isEmpty() &&
                state.first == -1 && state.second == -1 && state.mismatchMs == 0L)
            val used = mutableSetOf<Int>()
            var time = 0L
            var previousMismatch = false
            attempts.forEach { attempt ->
                require(attempt.first in deck.indices && attempt.second in deck.indices && attempt.first != attempt.second)
                require(attempt.first !in used && attempt.second !in used && attempt.atMs in time..state.elapsedMs)
                require(!previousMismatch || attempt.atMs - time >= MISMATCH_MS)
                previousMismatch = !state.isMatch(attempt)
                if (!previousMismatch) { used.add(attempt.first); used.add(attempt.second) }
                time = attempt.atMs
            }
            require(state.first !in used && state.second !in used)
            val remainingLock = if (previousMismatch) (MISMATCH_MS - (state.elapsedMs - time)).coerceAtLeast(0) else 0L
            require(state.mismatchMs == remainingLock)
            if (state.completed || attempts.size == MAX_ATTEMPTS) require(state.elapsedMs == time)
            if (state.mismatchMs > 0) {
                val last = requireNotNull(attempts.lastOrNull())
                require(!state.isMatch(last) && state.first == last.first && state.second == last.second)
            } else require(state.second == -1)
            state
        }.getOrNull()
    }
}
