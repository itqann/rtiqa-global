package com.rtiqa.backend.games

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.floor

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
        // Preserve the old no-telemetry training fallback; independently recount math telemetry when present.
        if (item.gameType == "MATH_SPEED" && item.items.isNotEmpty()) {
            val math = MathSessionVerifier.evaluate(item)
            return VerificationResult(
                isVerified = math.verified,
                recordType = if (math.verified) "VERIFIED_ACHIEVEMENT" else "TRAINING",
                verifiedCorrectCount = math.correct,
                verifiedTotalCount = item.totalCount,
                verifiedMistakesCount = math.mistakes,
                verifiedComboPeak = math.peak,
                verifiedDurationSeconds = item.durationSeconds
            )
        }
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

    fun verifyMathProblem(expression: String, answerStr: String): Boolean =
        MathAnswerVerifier.verify(expression, answerStr)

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

        val effectiveAttempts = if (item.gameType == "MATH_SPEED") total else total + mistakes
        val accuracyRatio = correct.toDouble() / effectiveAttempts.toDouble()
        val accuracyPercent = floor(accuracyRatio * 100.0 + 0.5).toInt().coerceIn(0, 100)

        val completionRatio = correct.toDouble() / total.toDouble()
        val comboBonus = floor((combo.toDouble() / total.toDouble()) * 150.0 + 0.5).toInt()
        val timeBonus = if (duration >= MIN_PLAUSIBLE_DURATION_SECONDS && completionRatio >= 0.5 &&
            !(item.gameType == "MATH_SPEED" && !verification.isVerified)) {
            floor(((90 - duration).coerceIn(0, 60) * 2.5) + 0.5).toInt()
        } else {
            0
        }

        val rawScore = floor(completionRatio * 550.0 + accuracyRatio * 150.0 + comboBonus + timeBonus + 0.5)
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
        var computedXp = floor(baseXp * accuracyFactor + streakBonus + 0.5)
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
