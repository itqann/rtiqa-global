package com.rtiqa.mobile.ui.games

import kotlin.math.roundToInt
import kotlin.random.Random

data class DynamicMathProblem(
    val questionAr: String,
    val questionEn: String,
    val options: List<Int>,
    val correctAnswer: Int,
    val explanationAr: String,
    val explanationEn: String,
    val topicTagAr: String,
    val topicTagEn: String
)

data class LearnerPerformanceProfile(
    val totalGamesPlayed: Int,
    val averageScore: Float,
    val averageAccuracyPercent: Int,
    val recommendedGame: GameType,
    val recommendedDifficulty: GameDifficulty,
    val weakestCategory: GameType,
    val recommendationAr: String,
    val recommendationEn: String
)

object AdaptiveGameEngine {

    fun mathQuestionCount(difficulty: GameDifficulty): Int = when (difficulty) {
        GameDifficulty.EASY, GameDifficulty.MEDIUM -> 8
        GameDifficulty.HARD, GameDifficulty.EXPERT -> 10
    }

    fun generateMathRound(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup = AgeGroup.JUNIORS,
        random: Random = Random.Default
    ): List<DynamicMathProblem> {
        val count = mathQuestionCount(difficulty)
        val usedQuestions = mutableSetOf<String>()
        val result = mutableListOf<DynamicMathProblem>()
        var attempts = 0
        while (result.size < count && attempts < count * 8) {
            attempts++
            val problem = generateMathProblem(difficulty, ageGroup, random)
            if (usedQuestions.add(problem.questionEn)) {
                result.add(problem)
            }
        }
        while (result.size < count) {
            result.add(generateMathProblem(difficulty, ageGroup, random))
        }
        return result
    }

    fun generateMathProblem(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup = AgeGroup.JUNIORS,
        random: Random = Random.Default
    ): DynamicMathProblem {
        return when (ageGroup) {
            AgeGroup.KIDS -> generateKidsMath(difficulty, random)
            AgeGroup.JUNIORS -> generateJuniorsMath(difficulty, random)
            AgeGroup.TEENS_ADULTS -> generateTeensAdultsMath(difficulty, random)
        }
    }

    private fun generateKidsMath(difficulty: GameDifficulty, random: Random): DynamicMathProblem {
        return when (difficulty) {
            GameDifficulty.EASY -> {
                val isAdd = random.nextBoolean()
                val a = random.nextInt(2, 16)
                val b = random.nextInt(1, 12)
                if (isAdd) {
                    val ans = a + b
                    buildMathProblem(
                        expr = "$a + $b = ?",
                        answer = ans,
                        expAr = "نجمع $a مع $b لنحصل على $ans.",
                        expEn = "Adding $a and $b equals $ans.",
                        tagAr = "جمع ذهني",
                        tagEn = "Mental Addition",
                        random = random
                    )
                } else {
                    val big = maxOf(a, b)
                    val small = minOf(a, b)
                    val ans = big - small
                    buildMathProblem(
                        expr = "$big - $small = ?",
                        answer = ans,
                        expAr = "عند طرح $small من $big يتبقى $ans.",
                        expEn = "Subtracting $small from $big leaves $ans.",
                        tagAr = "طرح ذهني",
                        tagEn = "Mental Subtraction",
                        random = random
                    )
                }
            }
            GameDifficulty.MEDIUM -> {
                when (random.nextInt(3)) {
                    0 -> {
                        val a = random.nextInt(15, 65)
                        val b = random.nextInt(10, 45)
                        val ans = a + b
                        buildMathProblem(
                            expr = "$a + $b = ?",
                            answer = ans,
                            expAr = "نجمع الآحاد ثم العشرات: $a + $b = $ans.",
                            expEn = "Add ones then tens: $a + $b = $ans.",
                            tagAr = "جمع",
                            tagEn = "Addition",
                            random = random
                        )
                    }
                    1 -> {
                        val big = random.nextInt(30, 95)
                        val small = random.nextInt(8, big)
                        val ans = big - small
                        buildMathProblem(
                            expr = "$big - $small = ?",
                            answer = ans,
                            expAr = "$big ناقص $small يساوي $ans.",
                            expEn = "$big minus $small equals $ans.",
                            tagAr = "طرح",
                            tagEn = "Subtraction",
                            random = random
                        )
                    }
                    else -> {
                        val a = random.nextInt(2, 10)
                        val b = random.nextInt(2, 10)
                        val ans = a * b
                        buildMathProblem(
                            expr = "$a × $b = ?",
                            answer = ans,
                            expAr = "$a ضرب $b يعني جمع العدد $a لنفسه $b مرات = $ans.",
                            expEn = "$a × $b means adding $a $b times = $ans.",
                            tagAr = "جدول الضرب",
                            tagEn = "Multiplication",
                            random = random
                        )
                    }
                }
            }
            GameDifficulty.HARD -> {
                if (random.nextBoolean()) {
                    val a = random.nextInt(4, 13)
                    val b = random.nextInt(3, 13)
                    val ans = a * b
                    buildMathProblem(
                        expr = "$a × $b = ?",
                        answer = ans,
                        expAr = "حاصل ضرب $a × $b = $ans.",
                        expEn = "Product of $a × $b is $ans.",
                        tagAr = "ضرب سريع",
                        tagEn = "Times Table",
                        random = random
                    )
                } else {
                    val divisor = random.nextInt(2, 11)
                    val quotient = random.nextInt(2, 13)
                    val dividend = divisor * quotient
                    buildMathProblem(
                        expr = "$dividend ÷ $divisor = ?",
                        answer = quotient,
                        expAr = "لأن $divisor × $quotient = $dividend، فإن $dividend ÷ $divisor = $quotient.",
                        expEn = "Since $divisor × $quotient = $dividend, $dividend ÷ $divisor = $quotient.",
                        tagAr = "قسمة متكافئة",
                        tagEn = "Exact Division",
                        random = random
                    )
                }
            }
            GameDifficulty.EXPERT -> {
                if (random.nextBoolean()) {
                    val factor = random.nextInt(3, 13)
                    val missing = random.nextInt(3, 13)
                    val product = factor * missing
                    buildMathProblem(
                        expr = "$factor × ? = $product",
                        answer = missing,
                        expAr = "لإيجاد العدد المجهول نقسم $product ÷ $factor = $missing.",
                        expEn = "To find the missing factor, divide $product ÷ $factor = $missing.",
                        tagAr = "معادلة بسيطة",
                        tagEn = "Missing Factor",
                        random = random
                    )
                } else {
                    val a = random.nextInt(15, 45)
                    val b = random.nextInt(10, 35)
                    val c = random.nextInt(5, 20)
                    val ans = a + b - c
                    buildMathProblem(
                        expr = "$a + $b - $c = ?",
                        answer = ans,
                        expAr = "أولاً $a + $b = ${a + b}، ثم نطرح $c لنحصل على $ans.",
                        expEn = "First $a + $b = ${a + b}, then subtract $c to get $ans.",
                        tagAr = "عمليات متتابعة",
                        tagEn = "Two-Step Math",
                        random = random
                    )
                }
            }
        }
    }

    private fun generateJuniorsMath(difficulty: GameDifficulty, random: Random): DynamicMathProblem {
        return when (difficulty) {
            GameDifficulty.EASY -> {
                val a = random.nextInt(12, 60)
                val b = random.nextInt(8, 45)
                if (random.nextBoolean()) {
                    buildMathProblem("$a + $b = ?", a + b, "مجموع $a و $b يساوي ${a + b}.", "Sum of $a and $b is ${a + b}.", "جمع", "Addition", random)
                } else {
                    val big = maxOf(a, b)
                    val small = minOf(a, b)
                    buildMathProblem("$big - $small = ?", big - small, "$big − $small = ${big - small}.", "$big − $small = ${big - small}.", "طرح", "Subtraction", random)
                }
            }
            GameDifficulty.MEDIUM -> {
                when (random.nextInt(3)) {
                    0 -> {
                        val a = random.nextInt(6, 16)
                        val b = random.nextInt(4, 15)
                        buildMathProblem("$a × $b = ?", a * b, "$a × $b = ${a * b}.", "$a × $b = ${a * b}.", "ضرب", "Multiplication", random)
                    }
                    1 -> {
                        val d = random.nextInt(3, 15)
                        val q = random.nextInt(4, 18)
                        buildMathProblem("${d * q} ÷ $d = ?", q, "${d * q} ÷ $d = $q لأن $d × $q = ${d * q}.", "${d * q} ÷ $d = $q because $d × $q = ${d * q}.", "قسمة", "Division", random)
                    }
                    else -> {
                        val n = random.nextInt(3, 16)
                        buildMathProblem("$n² = ?", n * n, "مربع العدد $n هو $n × $n = ${n * n}.", "$n squared is $n × $n = ${n * n}.", "الأسس", "Squares", random)
                    }
                }
            }
            GameDifficulty.HARD -> {
                if (random.nextBoolean()) {
                    val a = random.nextInt(4, 25)
                    val b = random.nextInt(2, 12)
                    val c = random.nextInt(2, 10)
                    val ans = a + (b * c)
                    buildMathProblem(
                        expr = "$a + $b × $c = ?",
                        answer = ans,
                        expAr = "تسبق عملية الضرب الجمع: $b × $c = ${b * c}، ثم $a + ${b * c} = $ans.",
                        expEn = "Multiplication comes before addition: $b × $c = ${b * c}, then $a + ${b * c} = $ans.",
                        tagAr = "أولوية العمليات",
                        tagEn = "Order of Ops",
                        random = random
                    )
                } else {
                    val pct = listOf(10, 20, 25, 50).random(random)
                    val base = when (pct) {
                        25 -> listOf(40, 80, 120, 160, 200).random(random)
                        else -> listOf(40, 60, 80, 100, 140, 200).random(random)
                    }
                    val ans = (base * pct) / 100
                    buildMathProblem(
                        expr = "$pct% × $base = ?",
                        answer = ans,
                        expAr = "حساب النسبة: ($pct ÷ 100) × $base = $ans.",
                        expEn = "Percentage calculation: ($pct / 100) × $base = $ans.",
                        tagAr = "النسبة المئوية",
                        tagEn = "Percentages",
                        random = random
                    )
                }
            }
            GameDifficulty.EXPERT -> {
                val x = random.nextInt(2, 16)
                val coef = random.nextInt(2, 7)
                val add = random.nextInt(3, 21)
                val total = coef * x + add
                buildMathProblem(
                    expr = "${coef}x + $add = $total  →  x = ?",
                    answer = x,
                    expAr = "نطرح $add من الطرفين: ${coef}x = ${total - add}، ثم نقسم على $coef فنجد x = $x.",
                    expEn = "Subtract $add: ${coef}x = ${total - add}, then divide by $coef to get x = $x.",
                    tagAr = "جبر مبكر",
                    tagEn = "Linear Algebra",
                    random = random
                )
            }
        }
    }

    private fun generateTeensAdultsMath(difficulty: GameDifficulty, random: Random): DynamicMathProblem {
        return when (difficulty) {
            GameDifficulty.EASY -> {
                val a = random.nextInt(25, 140)
                val b = random.nextInt(15, 95)
                if (random.nextBoolean()) {
                    buildMathProblem("$a + $b = ?", a + b, "$a + $b = ${a + b}.", "$a + $b = ${a + b}.", "جمع سريع", "Speed Sum", random)
                } else {
                    val m = random.nextInt(11, 20)
                    val n = random.nextInt(4, 15)
                    buildMathProblem("$m × $n = ?", m * n, "$m × $n = ${m * n}.", "$m × $n = ${m * n}.", "ضرب ذهني", "Mental Product", random)
                }
            }
            GameDifficulty.MEDIUM -> {
                if (random.nextBoolean()) {
                    val a = random.nextInt(8, 35)
                    val b = random.nextInt(3, 14)
                    val c = random.nextInt(2, 12)
                    val ans = a * b - c
                    buildMathProblem(
                        expr = "$a × $b - $c = ?",
                        answer = ans,
                        expAr = "نضرب أولاً: $a × $b = ${a * b}، ثم نطرح $c = $ans.",
                        expEn = "Multiply first: $a × $b = ${a * b}, then subtract $c = $ans.",
                        tagAr = "ترتيب العمليات",
                        tagEn = "Operations",
                        random = random
                    )
                } else {
                    val pct = listOf(15, 25, 30, 40, 75).random(random)
                    val base = listOf(80, 120, 200, 240, 400).random(random)
                    val ans = (pct * base) / 100
                    buildMathProblem(
                        expr = "$pct% of $base = ?",
                        answer = ans,
                        expAr = "$pct% من $base = ($pct × $base) ÷ 100 = $ans.",
                        expEn = "$pct% of $base = ($pct × $base) / 100 = $ans.",
                        tagAr = "نسب وتناسب",
                        tagEn = "Ratio & Percent",
                        random = random
                    )
                }
            }
            GameDifficulty.HARD -> {
                if (random.nextBoolean()) {
                    val x = random.nextInt(4, 22)
                    val a = random.nextInt(3, 9)
                    val b = random.nextInt(5, 30)
                    val c = a * x - b
                    buildMathProblem(
                        expr = "${a}x - $b = $c  →  x = ?",
                        answer = x,
                        expAr = "نضيف $b للطرفين: ${a}x = ${c + b}، ثم نقسم على $a فنحصل على x = $x.",
                        expEn = "Add $b to both sides: ${a}x = ${c + b}, then divide by $a so x = $x.",
                        tagAr = "معادلات خطية",
                        tagEn = "Linear Equations",
                        random = random
                    )
                } else {
                    val root = random.nextInt(6, 21)
                    val sq = root * root
                    val extra = random.nextInt(3, 18)
                    val ans = root + extra
                    buildMathProblem(
                        expr = "√$sq + $extra = ?",
                        answer = ans,
                        expAr = "الجذر التربيعي للعدد $sq هو $root، وبإضافة $extra يصبح الناتج $ans.",
                        expEn = "The square root of $sq is $root; adding $extra yields $ans.",
                        tagAr = "الجذور التربيعية",
                        tagEn = "Square Roots",
                        random = random
                    )
                }
            }
            GameDifficulty.EXPERT -> {
                when (random.nextInt(3)) {
                    0 -> {
                        val base = random.nextInt(3, 10)
                        val mul = random.nextInt(4, 15)
                        val add = random.nextInt(5, 25)
                        val ans = (base * base) + mul + add
                        buildMathProblem(
                            expr = "$base² + $mul + $add = ?",
                            answer = ans,
                            expAr = "$base² = ${base * base}، ثم نضيف $mul + $add = ${mul + add} ليصبح المجموع $ans.",
                            expEn = "$base² = ${base * base}, plus $mul + $add = ${mul + add} gives $ans.",
                            tagAr = "أسس وجمع ذهني",
                            tagEn = "Powers & Speed",
                            random = random
                        )
                    }
                    1 -> {
                        val x = random.nextInt(4, 18)
                        val div = random.nextInt(3, 8)
                        val offset = random.nextInt(4, 16)
                        val numerator = x * div
                        val rhs = x + offset
                        buildMathProblem(
                            expr = "(x ÷ $div) + $offset = $rhs  →  x = ?",
                            answer = numerator,
                            expAr = "نطرح $offset فنجد x ÷ $div = $x، إذن x = $x × $div = $numerator.",
                            expEn = "Subtract $offset: x ÷ $div = $x, therefore x = $x × $div = $numerator.",
                            tagAr = "جبر متقدم",
                            tagEn = "Algebraic Solve",
                            random = random
                        )
                    }
                    else -> {
                        val a = random.nextInt(14, 32)
                        val b = random.nextInt(11, 26)
                        val c = random.nextInt(10, 45)
                        val ans = (a * b) - c
                        buildMathProblem(
                            expr = "($a × $b) - $c = ?",
                            answer = ans,
                            expAr = "حاصل ضرب $a × $b = ${a * b}، وعند طرح $c نحصل على $ans.",
                            expEn = "Product $a × $b = ${a * b}, subtracting $c gives $ans.",
                            tagAr = "حساب سريع متقدم",
                            tagEn = "Expert Arithmetic",
                            random = random
                        )
                    }
                }
            }
        }
    }

    private fun buildMathProblem(
        expr: String,
        answer: Int,
        expAr: String,
        expEn: String,
        tagAr: String,
        tagEn: String,
        random: Random
    ): DynamicMathProblem {
        val options = mutableSetOf(answer)
        val deltaBound = maxOf(6, (answer * 0.25f).roundToInt().coerceAtMost(30))
        var guard = 0
        while (options.size < 4 && guard < 60) {
            guard++
            val candidate = when {
                guard % 4 == 0 && answer >= 10 -> answer + listOf(-10, 10, -2, 2).random(random)
                else -> answer + random.nextInt(-deltaBound, deltaBound + 1)
            }
            if (candidate >= 0 && candidate != answer) {
                options.add(candidate)
            }
        }
        var fallback = 1
        while (options.size < 4) {
            options.add(answer + fallback++)
        }
        return DynamicMathProblem(
            questionAr = expr,
            questionEn = expr,
            options = options.shuffled(random),
            correctAnswer = answer,
            explanationAr = expAr,
            explanationEn = expEn,
            topicTagAr = tagAr,
            topicTagEn = tagEn
        )
    }

    fun analyzePerformance(
        recentScores: List<GameScoreRecord>,
        statsByGame: Map<GameType, GameDomainStats> = emptyMap()
    ): LearnerPerformanceProfile {
        if (recentScores.isEmpty()) {
            return LearnerPerformanceProfile(
                totalGamesPlayed = 0,
                averageScore = 0f,
                averageAccuracyPercent = 0,
                recommendedGame = GameType.MATH_SPEED,
                recommendedDifficulty = GameDifficulty.EASY,
                weakestCategory = GameType.MATH_SPEED,
                recommendationAr = "ابدأ بجولة إحماء في سرعة الرياضيات لبناء رصيدك اليومي واختبار سرعتك الذهنية.",
                recommendationEn = "Start with a warm-up round in Math Speed to build your daily score and mental agility."
            )
        }

        val total = statsByGame.values.sumOf { it.gamesPlayed }.coerceAtLeast(recentScores.size)
        val avgScore = recentScores.map { it.score }.average().toFloat()
        val avgAccuracy = recentScores.map { it.accuracyPercent }.average().roundToInt().coerceIn(0, 100)

        // Identify the least-practiced or lowest-scoring game domain.
        val unplayedGame = GameType.entries.firstOrNull { (statsByGame[it]?.gamesPlayed ?: 0) == 0 }
        val weakest = unplayedGame ?: GameType.entries.minByOrNull { type ->
            val domainRecords = recentScores.filter { it.gameType == type }
            if (domainRecords.isEmpty()) Int.MIN_VALUE else domainRecords.map { it.score }.average().roundToInt()
        } ?: GameType.MATH_SPEED

        val latestDiff = recentScores.first().difficulty
        val recommendedDiff = when {
            avgAccuracy >= 85 && avgScore >= 680f -> when (latestDiff) {
                GameDifficulty.EASY -> GameDifficulty.MEDIUM
                GameDifficulty.MEDIUM -> GameDifficulty.HARD
                GameDifficulty.HARD -> GameDifficulty.EXPERT
                GameDifficulty.EXPERT -> GameDifficulty.EXPERT
            }
            avgAccuracy < 50 && latestDiff != GameDifficulty.EASY -> when (latestDiff) {
                GameDifficulty.EXPERT -> GameDifficulty.HARD
                GameDifficulty.HARD -> GameDifficulty.MEDIUM
                else -> GameDifficulty.EASY
            }
            else -> latestDiff
        }

        val recAr = if (unplayedGame != null) {
            "لتحقيق توازن ذهني شامل، جرّب الآن: ${weakest.titleAr} بمستوى ${recommendedDiff.displayNameAr}."
        } else if (avgAccuracy >= 85) {
            "دقتك الرائعة ($avgAccuracy%) تؤهلك للترقية إلى مستوى ${recommendedDiff.displayNameAr} في ${weakest.titleAr}."
        } else {
            "ركّز الآن على ${weakest.titleAr} بمستوى ${recommendedDiff.displayNameAr} لرفع متوسط الدقة وتثبيت المهارة."
        }

        val recEn = if (unplayedGame != null) {
            "For balanced cognitive training, try ${weakest.titleEn} at ${recommendedDiff.displayNameEn} difficulty."
        } else if (avgAccuracy >= 85) {
            "Your $avgAccuracy% accuracy unlocks ${recommendedDiff.displayNameEn} difficulty in ${weakest.titleEn}."
        } else {
            "Practice ${weakest.titleEn} at ${recommendedDiff.displayNameEn} level to boost accuracy and consistency."
        }

        return LearnerPerformanceProfile(
            totalGamesPlayed = total,
            averageScore = avgScore,
            averageAccuracyPercent = avgAccuracy,
            recommendedGame = weakest,
            recommendedDifficulty = recommendedDiff,
            weakestCategory = weakest,
            recommendationAr = recAr,
            recommendationEn = recEn
        )
    }
}
