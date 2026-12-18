package com.rtiqa.backend.games

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

object GameScoringPolicy {
    const val DAILY_GAME_XP_CAP = 600
    const val FULL_REWARD_ROUNDS_PER_GAME_PER_DAY = 5
    const val MAX_XP_PER_ROUND = 180
    const val MIN_PLAUSIBLE_DURATION_SECONDS = 3
    const val MAX_BATCH_SIZE = 25

    private val SESSION_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")

    val VALID_GAME_TYPES = setOf(
        "MATH_SPEED",
        "MEMORY_MATRIX",
        "LOGIC_PUZZLE",
        "WORD_VOCAB",
        "SCIENCE_TRIVIA"
    )

    val VALID_DIFFICULTIES = setOf("EASY", "MEDIUM", "HARD", "EXPERT")
    val VALID_AGE_GROUPS = setOf("KIDS", "JUNIORS", "TEENS_ADULTS")
    val VALID_RECORD_TYPES = setOf("TRAINING", "VERIFIED_ACHIEVEMENT")

    data class VerificationResult(
        val isVerified: Boolean,
        val recordType: String,
        val verifiedCorrectCount: Int,
        val verifiedTotalCount: Int,
        val verifiedMistakesCount: Int,
        val verifiedComboPeak: Int,
        val verifiedDurationSeconds: Int
    )

    data class EvaluatedOutcome(
        val score: Int,
        val maxScore: Int,
        val accuracyPercent: Int,
        val xpEarned: Int,
        val coinsEarned: Int,
        val capReachedToday: Boolean,
        val diminishedRewardApplied: Boolean,
        val isVerified: Boolean = true,
        val recordType: String = "VERIFIED_ACHIEVEMENT",
        val verifiedCorrectCount: Int = 0,
        val verifiedTotalCount: Int = 0,
        val verifiedMistakesCount: Int = 0,
        val verifiedDurationSeconds: Int = 0,
        val verifiedComboPeak: Int = 0
    )

    fun validateBatch(request: GameSyncBatchRequestDto): List<GameSessionSyncItemDto> {
        require(request.rounds.size in 1..MAX_BATCH_SIZE) {
            "Batch size must be between 1 and $MAX_BATCH_SIZE"
        }
        val seenSessionIds = HashSet<String>(request.rounds.size)
        return request.rounds.map { item ->
            val sessionId = item.sessionId.trim()
            val gameType = item.gameType.trim().uppercase()
            val difficulty = item.difficulty.trim().uppercase()
            val ageGroup = item.ageGroup.trim().uppercase()
            val recordType = if (item.recordType.trim().uppercase() in VALID_RECORD_TYPES) {
                item.recordType.trim().uppercase()
            } else {
                "TRAINING"
            }

            require(SESSION_ID_REGEX.matches(sessionId)) { "Invalid sessionId" }
            require(seenSessionIds.add(sessionId)) { "Duplicate sessionId in batch" }
            require(gameType in VALID_GAME_TYPES) { "Invalid gameType: $gameType" }
            require(difficulty in VALID_DIFFICULTIES) { "Invalid difficulty" }
            require(ageGroup in VALID_AGE_GROUPS) { "Invalid ageGroup" }
            require(item.totalCount in 1..100) { "Invalid totalCount" }
            require(item.correctCount in 0..item.totalCount) { "Invalid correctCount" }
            require(item.mistakesCount in 0..500) { "Invalid mistakesCount" }
            require(item.durationSeconds in 0..7200) { "Invalid durationSeconds" }
            require(item.comboPeak in 0..item.correctCount) { "Invalid comboPeak" }
            require(item.items.size <= 100) { "Invalid items telemetry count" }

            item.copy(
                sessionId = sessionId,
                gameType = gameType,
                difficulty = difficulty,
                ageGroup = ageGroup,
                recordType = recordType
            )
        }
    }

    fun verifySessionTelemetry(item: GameSessionSyncItemDto): VerificationResult {
        // Memory training and completed rounds both use the same bounded transcript verifier.
        if (item.gameType == "MEMORY_MATRIX") return verifyMemoryRound(item)

        // If explicitly requested as local training or without item telemetry:
        if (item.recordType == "TRAINING" || item.items.isEmpty()) {
            return VerificationResult(
                isVerified = false,
                recordType = "TRAINING",
                verifiedCorrectCount = item.correctCount.coerceIn(0, item.totalCount),
                verifiedTotalCount = item.totalCount.coerceIn(1, 100),
                verifiedMistakesCount = item.mistakesCount.coerceAtLeast(0),
                verifiedComboPeak = item.comboPeak.coerceIn(0, item.correctCount),
                verifiedDurationSeconds = item.durationSeconds.coerceAtLeast(0)
            )
        }

        // For VERIFIED_ACHIEVEMENT, telemetry item count must match totalCount
        if (item.items.size != item.totalCount) {
            return VerificationResult(
                isVerified = false,
                recordType = "TRAINING",
                verifiedCorrectCount = item.correctCount.coerceIn(0, item.totalCount),
                verifiedTotalCount = item.totalCount.coerceIn(1, 100),
                verifiedMistakesCount = item.mistakesCount.coerceAtLeast(0),
                verifiedComboPeak = item.comboPeak.coerceIn(0, item.correctCount),
                verifiedDurationSeconds = item.durationSeconds
            )
        }

        // Reject impossible inhuman speed (< 3s total or < 200ms avg per question)
        if (item.durationSeconds < MIN_PLAUSIBLE_DURATION_SECONDS || (item.durationSeconds * 1000L / item.totalCount) < 200L) {
            return VerificationResult(
                isVerified = false,
                recordType = "TRAINING",
                verifiedCorrectCount = 0,
                verifiedTotalCount = item.totalCount,
                verifiedMistakesCount = item.totalCount,
                verifiedComboPeak = 0,
                verifiedDurationSeconds = item.durationSeconds
            )
        }

        // Independently verify answers for all 5 games
        var computedCorrect = 0
        var computedMistakes = 0
        var currentStreak = 0
        var peakStreak = 0

        for (telemetry in item.items) {
            val isItemValid = verifyItemAnswer(item.gameType, telemetry)
            if (isItemValid) {
                computedCorrect++
                currentStreak++
                if (currentStreak > peakStreak) peakStreak = currentStreak
            } else {
                computedMistakes++
                currentStreak = 0
            }
        }

        // If client reported numbers that deviate from server-verified values, downgrade to training
        if (item.correctCount != computedCorrect || item.comboPeak > peakStreak) {
            return VerificationResult(
                isVerified = false,
                recordType = "TRAINING",
                verifiedCorrectCount = computedCorrect,
                verifiedTotalCount = item.totalCount,
                verifiedMistakesCount = computedMistakes.coerceAtLeast(item.mistakesCount),
                verifiedComboPeak = peakStreak,
                verifiedDurationSeconds = item.durationSeconds
            )
        }

        return VerificationResult(
            isVerified = true,
            recordType = "VERIFIED_ACHIEVEMENT",
            verifiedCorrectCount = computedCorrect,
            verifiedTotalCount = item.totalCount,
            verifiedMistakesCount = item.mistakesCount.coerceAtLeast(computedMistakes),
            verifiedComboPeak = peakStreak,
            verifiedDurationSeconds = item.durationSeconds
        )
    }

    /**
     * Check an ordered, position-bound transcript. This proves internal consistency,
     * not that an untrusted offline client was operated by a human.
     */
    private fun verifyMemoryRound(item: GameSessionSyncItemDto): VerificationResult {
        val expectedPairs = when (item.difficulty) {
            "EASY" -> 4
            "MEDIUM" -> 6
            "HARD" -> 8
            "EXPERT" -> 10
            else -> return VerificationResult(false, "TRAINING", 0, 1, 0, 0, 0)
        }
        val duration = item.durationSeconds.coerceIn(0, 7200)
        // Invalid nonempty transcripts never earn rewards from client-claimed metrics.
        fun invalid() = VerificationResult(false, "TRAINING", 0, expectedPairs, 0, 0, duration)
        val allowed = AuthoritativeGameCatalog.MEMORY_CONCEPT_IDS_BY_AGE[item.ageGroup] ?: return invalid()
        if (item.totalCount != expectedPairs || item.correctCount !in 0..expectedPairs ||
            item.mistakesCount !in 0..500 || item.comboPeak !in 0..item.correctCount ||
            item.durationSeconds !in 0..7200) return invalid()

        // Old APKs submitted no transcript. Keep their personal history as training only.
        // They cannot qualify as validated achievements or earn coins.
        if (item.items.isEmpty()) {
            return VerificationResult(false, "TRAINING", item.correctCount, expectedPairs,
                item.mistakesCount, item.comboPeak, duration)
        }
        if (item.items.size != item.correctCount + item.mistakesCount || item.items.size > 100) return invalid()

        val board = mutableMapOf<Int, String>()
        val conceptSlots = mutableMapOf<String, Int>()
        val matched = mutableSetOf<Int>()
        val pattern = Regex("^memory-v1:([0-9]{1,2}):([a-z][a-z0-9_]{0,31})$")
        fun position(raw: String): Int? {
            if (raw.length > 46) return null
            val match = pattern.matchEntire(raw) ?: return null
            val index = match.groupValues[1].toInt()
            val concept = match.groupValues[2]
            if (index !in 0 until expectedPairs * 2 || concept !in allowed) return null
            val old = board[index]
            if (old != null && old != concept) return null
            if (old == null) {
                if (concept !in conceptSlots && conceptSlots.size == expectedPairs) return null
                val slots = (conceptSlots[concept] ?: 0) + 1
                if (slots > 2) return null
                conceptSlots[concept] = slots
                board[index] = concept
            }
            return index
        }
        var correct = 0
        var mistakes = 0
        var streak = 0
        var peak = 0
        var elapsed = 0L
        var previousMismatch = false
        val durationMs = duration * 1000L
        for (attempt in item.items) {
            val first = position(attempt.itemId) ?: return invalid()
            val second = position(attempt.selectedAnswer) ?: return invalid()
            if (first == second || first in matched || second in matched ||
                attempt.responseTimeMs !in 0..durationMs ||
                (previousMismatch && attempt.responseTimeMs < 700L)) return invalid()
            elapsed += attempt.responseTimeMs
            if (elapsed > durationMs) return invalid()
            val match = board[first] == board[second]
            if (attempt.isCorrect != match) return invalid()
            previousMismatch = !match
            if (match) {
                matched.add(first); matched.add(second)
                correct++
                streak++
                peak = maxOf(peak, streak)
            } else {
                mistakes++
                streak = 0
            }
        }
        if (correct != item.correctCount || mistakes != item.mistakesCount || peak != item.comboPeak) return invalid()
        val complete = correct == expectedPairs && matched.size == expectedPairs * 2 &&
            board.size == expectedPairs * 2
        if (complete && elapsed < durationMs - 1000L) return invalid()
        val verified = complete && item.recordType == "VERIFIED_ACHIEVEMENT" &&
            elapsed >= 3000L && elapsed >= item.items.size * 200L
        // This is consistency validation for personal progress, not proof of human play.
        return VerificationResult(verified, if (verified) "VERIFIED_ACHIEVEMENT" else "TRAINING",
            correct, expectedPairs, mistakes, peak, duration)
    }

    fun verifyItemAnswer(gameType: String, item: GameItemTelemetryDto): Boolean {
        return when (gameType) {
            "MATH_SPEED" -> verifyMathProblem(item.itemId, item.selectedAnswer)
            "MEMORY_MATRIX" -> verifyMemoryMatch(item.itemId, item.selectedAnswer)
            "LOGIC_PUZZLE" -> verifyLogicPuzzle(item.itemId, item.selectedAnswer)
            "WORD_VOCAB" -> verifyWordChallenge(item.itemId, item.selectedAnswer)
            "SCIENCE_TRIVIA" -> verifyScienceQuestion(item.itemId, item.selectedAnswer)
            else -> false
        }
    }

    private fun verifyMemoryMatch(itemId: String, selectedAnswer: String): Boolean {
        val cleanItemId = itemId.trim().removePrefix("pair_")
        val cleanAnswer = selectedAnswer.trim().removePrefix("pair_")
        // In memory matrix, item id and selected answer represent the matched cards
        if (cleanItemId.equals(cleanAnswer, ignoreCase = true)) {
            return AuthoritativeGameCatalog.MEMORY_CONCEPT_IDS.contains(cleanItemId.lowercase())
        }
        return false
    }

    private fun verifyLogicPuzzle(puzzleId: String, selectedAnswer: String): Boolean {
        val answers = AuthoritativeGameCatalog.LOGIC_PUZZLE_ANSWERS[puzzleId.trim()] ?: return false
        val cleanAns = selectedAnswer.trim()
        return answers.any { it.equals(cleanAns, ignoreCase = true) }
    }

    private fun verifyWordChallenge(wordId: String, selectedAnswer: String): Boolean {
        val answers = AuthoritativeGameCatalog.WORD_CHALLENGE_ANSWERS[wordId.trim()] ?: return false
        val cleanAns = selectedAnswer.trim()
        return answers.any { it.equals(cleanAns, ignoreCase = true) }
    }

    private fun verifyScienceQuestion(questionId: String, selectedAnswer: String): Boolean {
        val answers = AuthoritativeGameCatalog.SCIENCE_QUESTION_ANSWERS[questionId.trim()] ?: return false
        val cleanAns = selectedAnswer.trim()
        return answers.any { it.equals(cleanAns, ignoreCase = true) }
    }

    fun verifyMathProblem(expression: String, answerStr: String): Boolean {
        val userAns = answerStr.trim().toIntOrNull() ?: return false
        val clean = expression
            .replace("= ?", "")
            .replace("=?", "")
            .replace("?", "")
            .replace("=", "")
            .replace("→", "")
            .replace("−", "-")
            .replace("×", "*")
            .replace("÷", "/")
            .trim()

        // 1. Missing factor equation: e.g. "4 * = 20" or "4 * x = 20"
        val missingFactorRegex = Regex("""^(\d+)\s*\*.*=\s*(\d+)$""")
        missingFactorRegex.find(clean)?.let { match ->
            val factor = match.groupValues[1].toIntOrNull() ?: return false
            val prod = match.groupValues[2].toIntOrNull() ?: return false
            if (factor != 0 && prod % factor == 0) {
                return (prod / factor) == userAns
            }
        }

        // 2. Linear equation: e.g. "3x + 5 = 20 x" or "3x - 5 = 10 x"
        val linearRegex = Regex("""^(\d+)x\s*([\+\-])\s*(\d+)\s*=\s*(\d+).*$""")
        linearRegex.find(clean)?.let { match ->
            val coef = match.groupValues[1].toIntOrNull() ?: return false
            val sign = match.groupValues[2]
            val c = match.groupValues[3].toIntOrNull() ?: return false
            val total = match.groupValues[4].toIntOrNull() ?: return false
            val target = if (sign == "+") total - c else total + c
            if (coef != 0 && target % coef == 0) {
                return (target / coef) == userAns
            }
        }

        // 3. Division linear equation: e.g. "(x / 3) + 4 = 10 x"
        val divLinearRegex = Regex("""^\(x\s*\/\s*(\d+)\)\s*([\+\-])\s*(\d+)\s*=\s*(\d+).*$""")
        divLinearRegex.find(clean)?.let { match ->
            val div = match.groupValues[1].toIntOrNull() ?: return false
            val sign = match.groupValues[2]
            val offset = match.groupValues[3].toIntOrNull() ?: return false
            val rhs = match.groupValues[4].toIntOrNull() ?: return false
            val diff = if (sign == "+") rhs - offset else rhs + offset
            return (diff * div) == userAns
        }

        // 4. Powers with additions: e.g. "3² + 4 + 5" or "3^2 + 4 + 5"
        val powerMultiRegex = Regex("""^(\d+)[²\^2]\s*\+\s*(\d+)\s*\+\s*(\d+)$""")
        powerMultiRegex.find(clean)?.let { match ->
            val base = match.groupValues[1].toIntOrNull() ?: return false
            val b = match.groupValues[2].toIntOrNull() ?: return false
            val c = match.groupValues[3].toIntOrNull() ?: return false
            return (base * base + b + c) == userAns
        }

        // 5. Simple square: e.g. "5²" or "5^2"
        val squareRegex = Regex("""^(\d+)[²\^2]$""")
        squareRegex.find(clean)?.let { match ->
            val base = match.groupValues[1].toIntOrNull() ?: return false
            return (base * base) == userAns
        }

        // 6. Square root plus extra: e.g. "√64 + 5"
        val sqrtRegex = Regex("""^[√]\s*(\d+)\s*\+\s*(\d+)$""")
        sqrtRegex.find(clean)?.let { match ->
            val sq = match.groupValues[1].toDoubleOrNull() ?: return false
            val extra = match.groupValues[2].toIntOrNull() ?: return false
            val root = sqrt(sq).roundToInt()
            if (root * root == sq.toInt()) {
                return (root + extra) == userAns
            }
        }

        // 7. Percentages: e.g. "25% * 200" or "25% of 200"
        val pctRegex = Regex("""^(\d+)%\s*(?:\*|of)\s*(\d+)$""")
        pctRegex.find(clean)?.let { match ->
            val pct = match.groupValues[1].toIntOrNull() ?: return false
            val base = match.groupValues[2].toIntOrNull() ?: return false
            return ((base * pct) / 100) == userAns
        }

        // 8. Three operands with mixed ops:
        // 8a. "a + b * c" (multiplication first)
        val mixedAddMulRegex = Regex("""^(\d+)\s*\+\s*(\d+)\s*\*\s*(\d+)$""")
        mixedAddMulRegex.find(clean)?.let { match ->
            val a = match.groupValues[1].toIntOrNull() ?: return false
            val b = match.groupValues[2].toIntOrNull() ?: return false
            val c = match.groupValues[3].toIntOrNull() ?: return false
            return (a + (b * c)) == userAns
        }

        // 8b. "a * b - c"
        val mixedMulSubRegex = Regex("""^(\d+)\s*\*\s*(\d+)\s*-\s*(\d+)$""")
        mixedMulSubRegex.find(clean)?.let { match ->
            val a = match.groupValues[1].toIntOrNull() ?: return false
            val b = match.groupValues[2].toIntOrNull() ?: return false
            val c = match.groupValues[3].toIntOrNull() ?: return false
            return ((a * b) - c) == userAns
        }

        // 8c. "a + b - c"
        val mixedAddSubRegex = Regex("""^(\d+)\s*\+\s*(\d+)\s*-\s*(\d+)$""")
        mixedAddSubRegex.find(clean)?.let { match ->
            val a = match.groupValues[1].toIntOrNull() ?: return false
            val b = match.groupValues[2].toIntOrNull() ?: return false
            val c = match.groupValues[3].toIntOrNull() ?: return false
            return (a + b - c) == userAns
        }

        // 9. Standard binary operation: "a op b"
        val binaryRegex = Regex("""^(-?\d+)\s*([\+\-\*\/])\s*(-?\d+)$""")
        binaryRegex.find(clean)?.let { match ->
            val a = match.groupValues[1].toIntOrNull() ?: return false
            val op = match.groupValues[2]
            val b = match.groupValues[3].toIntOrNull() ?: return false
            val expected = when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (b != 0) a / b else null
                else -> null
            }
            return expected != null && expected == userAns
        }

        return false
    }

    // Non-negative bounded metrics, with a single rounding step at the end of the fraction.
    private fun roundedRatio(numerator: Long, denominator: Int): Int =
        ((numerator + denominator / 2) / denominator).toInt()

    fun evaluate(
        item: GameSessionSyncItemDto,
        todayXpAlreadyEarned: Int,
        todayRoundsForSameGame: Int
    ): EvaluatedOutcome {
        val verification = verifySessionTelemetry(item)

        val total = verification.verifiedTotalCount.coerceIn(1, 100)
        val correct = verification.verifiedCorrectCount.coerceIn(0, total)
        val mistakes = verification.verifiedMistakesCount.coerceIn(0, 500)
        val duration = verification.verifiedDurationSeconds.coerceIn(0, 7200)
        val combo = verification.verifiedComboPeak.coerceIn(0, correct)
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
                isVerified = verification.isVerified,
                recordType = verification.recordType,
                verifiedCorrectCount = correct,
                verifiedTotalCount = total,
                verifiedMistakesCount = mistakes,
                verifiedDurationSeconds = duration,
                verifiedComboPeak = combo
            )
        }

        val effectiveAttempts = if (item.gameType == "MEMORY_MATRIX") {
            (correct + mistakes).coerceAtLeast(1)
        } else total + mistakes
        val accuracyRatio = correct.toDouble() / effectiveAttempts.toDouble()
        val accuracyPercent = floor(accuracyRatio * 100.0 + 0.5).toInt().coerceIn(0, 100)

        val completionRatio = correct.toDouble() / total.toDouble()
        val comboBonus = floor((combo.toDouble() / total.toDouble()) * 150.0 + 0.5).toInt()
        val timeBonus = if (duration >= MIN_PLAUSIBLE_DURATION_SECONDS && completionRatio >= 0.5) {
            floor(((90 - duration).coerceIn(0, 60) * 2.5) + 0.5).toInt()
        } else {
            0
        }

        val rawScore = if (item.gameType == "MEMORY_MATRIX") {
            roundedRatio(correct.toLong() * (550 * effectiveAttempts + 150 * total), total * effectiveAttempts) +
                comboBonus + timeBonus
        } else floor(completionRatio * 550.0 + accuracyRatio * 150.0 + comboBonus + timeBonus + 0.5)
            .toInt()
            .coerceIn(0, maxScore)

        // Training mode / unverified sessions: provide personal score but nominal training reward (0 coins, max 5 XP)
        if (!verification.isVerified || verification.recordType == "TRAINING") {
            val trainingXp = if (duration >= MIN_PLAUSIBLE_DURATION_SECONDS) minOf(5, correct * 2) else 0
            val remainingAllowance = (DAILY_GAME_XP_CAP - todayXpAlreadyEarned.coerceAtLeast(0)).coerceAtLeast(0)
            return EvaluatedOutcome(
                score = rawScore,
                maxScore = maxScore,
                accuracyPercent = accuracyPercent,
                xpEarned = minOf(trainingXp, remainingAllowance),
                coinsEarned = 0,
                capReachedToday = remainingAllowance == 0,
                diminishedRewardApplied = false,
                isVerified = false,
                recordType = "TRAINING",
                verifiedCorrectCount = correct,
                verifiedTotalCount = total,
                verifiedMistakesCount = mistakes,
                verifiedDurationSeconds = duration,
                verifiedComboPeak = combo
            )
        }

        val (basePerCorrect, multiplier) = when (item.difficulty) {
            "EASY" -> 12 to 1.0
            "MEDIUM" -> 15 to 1.4
            "HARD" -> 18 to 1.8
            "EXPERT" -> 22 to 2.2
            else -> 12 to 1.0
        }

        val baseXp = correct * basePerCorrect * multiplier
        val accuracyFactor = 0.65 + (0.35 * accuracyRatio)
        val streakBonus = if (combo >= 3) combo * 2 else 0
        var computedXp = if (item.gameType == "MEMORY_MATRIX") {
            val baseTenths = correct.toLong() * basePerCorrect * (multiplier * 10).roundToInt()
            val weighted = roundedRatio(baseTenths * (65 * effectiveAttempts + 35 * correct), 1000 * effectiveAttempts)
            (weighted + streakBonus).coerceIn(0, MAX_XP_PER_ROUND)
        } else floor(baseXp * accuracyFactor + streakBonus + 0.5)
            .toInt()
            .coerceIn(0, MAX_XP_PER_ROUND)

        val diminished = todayRoundsForSameGame >= FULL_REWARD_ROUNDS_PER_GAME_PER_DAY
        if (diminished) {
            computedXp = floor(computedXp * 0.25 + 0.5).toInt().coerceAtLeast(5)
        }

        val remainingDailyAllowance = (DAILY_GAME_XP_CAP - todayXpAlreadyEarned.coerceAtLeast(0)).coerceAtLeast(0)
        val cappedXp = computedXp.coerceAtMost(remainingDailyAllowance)
        val capReached = remainingDailyAllowance == 0 || (todayXpAlreadyEarned + cappedXp >= DAILY_GAME_XP_CAP)

        val coinsEarned = when {
            cappedXp <= 0 -> 0
            diminished -> 1
            accuracyPercent >= 85 && completionRatio >= 0.8 -> 8
            completionRatio >= 0.5 -> 5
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
            recordType = "VERIFIED_ACHIEVEMENT",
            verifiedCorrectCount = correct,
            verifiedTotalCount = total,
            verifiedMistakesCount = mistakes,
            verifiedDurationSeconds = duration,
            verifiedComboPeak = combo
        )
    }

    fun computeConsecutiveDays(daysDesc: List<String>, todayUtc: LocalDate = LocalDate.now(ZoneOffset.UTC)): Int {
        if (daysDesc.isEmpty()) return 0
        val parsedDays = daysDesc.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .distinct()
            .sortedDescending()
        if (parsedDays.isEmpty()) return 0
        val todayEpoch = todayUtc.toEpochDay()
        if (parsedDays.first().toEpochDay() < todayEpoch - 1) return 0
        var streak = 1
        for (i in 0 until parsedDays.lastIndex) {
            if (parsedDays[i].toEpochDay() - parsedDays[i + 1].toEpochDay() == 1L) {
                streak++
            } else {
                break
            }
        }
        return streak
    }
}
