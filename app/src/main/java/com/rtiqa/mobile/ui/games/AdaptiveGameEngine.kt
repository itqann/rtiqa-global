package com.rtiqa.mobile.ui.games

import kotlin.random.Random

data class DynamicMathProblem(
    val questionAr: String,
    val questionEn: String,
    val options: List<Int>,
    val correctAnswer: Int,
    val explanationAr: String,
    val explanationEn: String
)

data class LearnerPerformanceProfile(
    val totalGamesPlayed: Int,
    val averageScore: Float,
    val preferredDifficulty: GameDifficulty,
    val weakestCategory: String,
    val recommendationAr: String,
    val recommendationEn: String
)

object AdaptiveGameEngine {

    fun generateMathProblem(difficulty: GameDifficulty, isArabic: Boolean): DynamicMathProblem {
        val raw = when (difficulty) {
            GameDifficulty.EASY -> Triple(Random.nextInt(1, 20), Random.nextInt(1, 20), if (Random.nextBoolean()) "+" else "-")
            GameDifficulty.MEDIUM -> Triple(Random.nextInt(10, 100), Random.nextInt(5, 50), listOf("+", "-", "*").random())
            GameDifficulty.HARD -> Triple(Random.nextInt(20, 200), Random.nextInt(10, 50), listOf("*", "/").random())
            GameDifficulty.EXPERT -> Triple(Random.nextInt(50, 500), Random.nextInt(12, 99), listOf("*", "/").random())
        }

        var num1 = raw.first
        var num2 = raw.second
        val op = raw.third

        val answer = when (op) {
            "+" -> num1 + num2
            "-" -> if (num1 >= num2) num1 - num2 else { val t = num1; num1 = num2; num2 = t; num1 - num2 }
            "*" -> num1 * num2
            "/" -> {
                if (num2 == 0) num2 = 1
                val product = num1 * num2
                num1 = product
                num1 / num2
            }
            else -> num1 + num2
        }

        val qAr = "$num1 $op $num2 = ?"
        val qEn = "$num1 $op $num2 = ?"

        val options = mutableSetOf(answer)
        while (options.size < 4) {
            val offset = Random.nextInt(-10, 11)
            val fake = answer + if (offset == 0) 3 else offset
            if (fake >= 0) options.add(fake)
        }
        val shuffledOptions = options.shuffled()

        val explanationAr = "النتيجة الصحيحة تتم حسابها بتطبيق قواعد العمليات الحسابية بدقة."
        val explanationEn = "The correct result is computed by applying arithmetic operation rules."

        return DynamicMathProblem(qAr, qEn, shuffledOptions, answer, explanationAr, explanationEn)
    }

    fun analyzePerformance(recentScores: List<GameScoreRecord>): LearnerPerformanceProfile {
        if (recentScores.isEmpty()) {
            return LearnerPerformanceProfile(
                totalGamesPlayed = 0,
                averageScore = 0f,
                preferredDifficulty = GameDifficulty.MEDIUM,
                weakestCategory = "Math",
                recommendationAr = "ابدأ بلعب تحدي سرعة الرياضيات لتحسين سرعة البديهة.",
                recommendationEn = "Start with Math Speed to improve mental agility."
            )
        }

        val total = recentScores.size
        val avg = recentScores.map { it.score }.average().toFloat()
        val diffCounts = recentScores.groupingBy { it.difficulty }.eachCount()
        val prefDiff = diffCounts.maxByOrNull { it.value }?.key ?: GameDifficulty.MEDIUM

        val typeCounts = recentScores.groupingBy { it.gameType }.eachCount()
        val weakest = typeCounts.minByOrNull { it.value }?.key?.name ?: "GENERAL"

        return LearnerPerformanceProfile(
            totalGamesPlayed = total,
            averageScore = avg,
            preferredDifficulty = prefDiff,
            weakestCategory = weakest,
            recommendationAr = "أداء ممتاز! ننصحك بزيادة مستوى الصعوبة لتحدي قدراتك الذهنية أكثر.",
            recommendationEn = "Great performance! We recommend increasing difficulty to challenge your cognitive limits."
        )
    }
}
