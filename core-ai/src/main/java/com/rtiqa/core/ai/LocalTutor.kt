package com.rtiqa.core.ai

import java.math.BigDecimal
import java.math.RoundingMode

enum class StudyLevel { PRIMARY, STANDARD, ADVANCED }
data class StudyLesson(val id: String, val title: String, val content: String)
data class Practice(val expected: String, val hint: String, val attempts: Int = 0)
data class StudyReply(val text: String, val practice: Practice? = null, val grade: Boolean? = null, val canExplain: Boolean = false)

/** Bounded, deterministic learning tools. No generative model, network or analytics. */
object LocalTutor {
    private val arithmetic = Regex(
        """(?:(?:كم|ما|هو|ناتج|حاصل|ضرب|احسب|قيمة|what|is|calculate|solve)\s+)*([+-]?\d{1,9}(?:\.\d{1,4})?)\s*(\+|-|×|x|\*|/|÷|زائد|ناقص|ضرب|في|على|plus|minus|times|divided by)\s*([+-]?\d{1,9}(?:\.\d{1,4})?)\s*[=؟?]?\s*"""
    )
    private fun normalized(s: String) = s.lowercase().trim().map {
        when (it) {
            in '٠'..'٩' -> '0' + (it - '٠')
            in '۰'..'۹' -> '0' + (it - '۰')
            '٫' -> '.'
            '−' -> '-'
            else -> it
        }
    }.joinToString("").replace(Regex("""[\u064B-\u065Fـ]"""), "")
    private fun BigDecimal.plain() = stripTrailingZeros().toPlainString()
    private fun calculate(q: String, ar: Boolean, level: StudyLevel): StudyReply? {
        val (left, op, right) = arithmetic.matchEntire(q)?.destructured ?: return null
        val a = left.toBigDecimal()
        val b = right.toBigDecimal()
        val symbol = when (op) {
            "+", "زائد", "plus" -> "+"
            "-", "ناقص", "minus" -> "−"
            "÷", "/", "على", "divided by" -> "÷"
            else -> "×"
        }
        if (symbol == "÷" && b.signum() == 0) return StudyReply(
            if (ar) "القسمة على صفر غير معرّفة. اختر مقسومًا عليه غير الصفر." else "Division by zero is undefined. Choose a nonzero divisor."
        )
        val value = when (symbol) {
            "+" -> a + b
            "−" -> a - b
            "×" -> a * b
            else -> a.divide(b, 10, RoundingMode.HALF_UP)
        }
        val exact = symbol != "÷" || (value * b).compareTo(a) == 0
        val relation = if (exact) "=" else "≈"
        val result = value.plain()
        val equation = "$left $symbol $right $relation $result"
        val step = when (symbol) {
            "×" -> {
                val tens = b.divideToIntegralValue(BigDecimal.TEN) * BigDecimal.TEN
                if (tens.signum() != 0 && b != tens) {
                    val units = b - tens
                    "$left × (${tens.plain()} + ${units.plain()}) = ${(a * tens).plain()} + ${(a * units).plain()}"
                } else "$right × $left = $result"
            }
            "+" -> "$result − ($right) = $left"
            "−" -> "$result + ($right) = $left"
            else -> "$result × ($right) $relation $left"
        }
        val note = if (ar) "طريقة التحقق" else "Check your work"
        val prompt = if (level == StudyLevel.ADVANCED) {
            if (ar) "هل يمكنك إثبات النتيجة بطريقة ثانية؟" else "Can you prove this another way?"
        } else if (ar) "جرّب الآن تغيير العدد الأول بمقدار واحد." else "Now increase the first number by one."
        return StudyReply("\u2066$equation\u2069\n$note\n\u2066$step\u2069\n$prompt")
    }

    private val words = Regex("""[\p{L}]{4,32}""")
    private val ignored = setOf("which", "what", "from", "that", "with", "this", "about", "درس", "الدرس", "اشرح", "التي", "الذي", "تكون", "وهذا", "بشكل")
    private fun tokens(s: String) = words.findAll(normalized(s)).map { it.value }.filterNot { it in ignored }.toSet()
    private fun sentences(content: String) = content.take(12000)
        .replace(Regex("""https?://\S+"""), "")
        .replace(Regex("""[#*_${'\u0060'}]"""), "")
        .split(Regex("""(?<=[.!?؟؛])\s+|[\r\n]+""")).map { it.trim() }
        .filter { it.length >= 8 }.take(100)

    private fun drill(ar: Boolean, lesson: StudyLesson?, level: StudyLevel, turn: Int): StudyReply {
        if (lesson != null) {
            val candidates = sentences(lesson.content).mapNotNull { line ->
                val match = words.findAll(line.take(220)).filterNot { normalized(it.value) in ignored }
                    .maxByOrNull { it.value.length } ?: return@mapNotNull null
                val masked = line.take(240).replace(match.value, "____")
                val hint = if (ar) "تبدأ الكلمة بحرف ${match.value.first()}" else "The word starts with ${match.value.first()}"
                StudyReply((if (ar) "أكمل من الدرس" else "Fill the gap from the lesson") + "\n$masked",
                    Practice(match.value, hint))
            }
            if (candidates.isNotEmpty()) return candidates[turn % candidates.size]
            return StudyReply(if (ar) "أحتاج فقرة أطول من الدرس لبناء تمرين." else "I need a longer passage to build a practice question.")
        }
        val a = when (level) {
            StudyLevel.PRIMARY -> 3 + turn % 6
            StudyLevel.STANDARD -> 12 + turn % 9
            StudyLevel.ADVANCED -> 24 + turn % 25
        }
        val b = if (level == StudyLevel.ADVANCED) 12 + turn % 8 else 2 + turn % 5
        val add = level == StudyLevel.PRIMARY
        val formula = "$a ${if (add) "+" else "×"} $b"
        val hint = when {
            add && ar -> "ابدأ من $a وتقدّم $b خطوات."
            add -> "Start at $a and count forward $b steps."
            ar -> "جرّب $a × ${b - 1} ثم أضف $a."
            else -> "Start with $a × ${b - 1}, then add $a."
        }
        val answer = if (add) a + b else a * b
        return StudyReply((if (ar) "اكتب الناتج" else "Enter the answer") + "\n\u2066$formula = ?\u2069", Practice(answer.toString(), hint))
    }

    private fun feedback(q: String, exercise: Practice, ar: Boolean): StudyReply {
        val wanted = normalized(exercise.expected)
        val correct = q == wanted || (wanted.toBigDecimalOrNull() != null &&
            Regex("""[+-]?\d{1,12}(?:\.\d{1,5})?""").matches(q) &&
            q.toBigDecimal().compareTo(wanted.toBigDecimal()) == 0)
        return when {
            correct -> StudyReply(if (ar) "أحسنت! إجابتك صحيحة. اطلب تمرينًا آخر لتثبيت الفكرة."
                else "Correct! Try another problem to make it stick.", grade = true)
            exercise.attempts == 0 -> StudyReply(
                (if (ar) "حاول مرة أخرى. " else "Try once more. ") + exercise.hint, exercise.copy(attempts = 1))
            else -> StudyReply((if (ar) "الإجابة هي " else "The answer is ") + exercise.expected + ".\n" + exercise.hint, grade = false)
        }
    }

    fun reply(
        prompt: String, ar: Boolean, lesson: StudyLesson? = null, level: StudyLevel = StudyLevel.STANDARD,
        practice: Practice? = null, turn: Int = 0
    ): StudyReply {
        val q = normalized(prompt.take(1000))
        fun has(vararg keys: String) = keys.any { q.contains(it) }
        fun say(a: String, e: String) = if (ar) a else e
        if (practice != null && q == normalized(practice.expected)) return feedback(q, practice, ar)
        if (has("اختبرني", "تمرين", "quiz me", "practice", "test me")) return drill(ar, lesson, level, turn)
        if (practice != null && has("تلميح", "hint")) return StudyReply(practice.hint, practice)
        if (practice != null && q.length in 1..45 && !q.contains(' ') && !q.contains('?') && !q.contains('؟')) {
            return feedback(q, practice, ar)
        }
        calculate(q, ar, level)?.let { return it }
        if (has("خطة", "خطه", "study plan", "revision plan")) {
            val topic = lesson?.title ?: say("المادة التي تختارها", "your chosen subject")
            val minutes = when (level) { StudyLevel.PRIMARY -> 10; StudyLevel.STANDARD -> 20; StudyLevel.ADVANCED -> 35 }
            return StudyReply(say(
                "خطة أسبوعين لدراسة $topic، $minutes دقيقة يوميًا\n١–٣  اقرأ جزءًا قصيرًا كل يوم واشرحه من الذاكرة.\n٤–٦  طبّق مثالين وسجّل موضع الخطأ.\n٧  اختبر نفسك دون كتاب.\n٨–١٠  أعد حل ما أخطأت فيه بعد يوم ثم بعد ثلاثة أيام.\n١١–١٣  امزج تمارين قديمة وجديدة.\n١٤  اختبر نفسك وقارن النتيجة باليوم السابع.",
                "Two weeks on $topic · $minutes minutes a day\nDays 1–3  Read a short section and recall it aloud.\n4–6  Solve two examples daily and log mistakes.\n7  Take a closed-book quiz.\n8–10  Revisit missed items after one day and three days.\n11–13  Mix old and new exercises.\n14  Retest and compare with day 7."
            ))
        }
        if (lesson != null) {
            val lines = sentences(lesson.content)
            val terms = tokens(q)
            val summary = has("لخص", "ملخص", "اشرح الدرس", "أهم", "summar", "explain the lesson", "main idea")
            val ranked = if (summary) lines else lines.map { it to tokens(it).intersect(terms).size }
                .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
            if (ranked.isNotEmpty()) {
                val count = level.ordinal + 1
                return StudyReply(say("من درس «${lesson.title}»", "From ${lesson.title}") + "\n" +
                    ranked.distinct().take(count).joinToString("\n") { "• " + it.take(350) } +
                    "\n\n" + when (level) {
                        StudyLevel.PRIMARY -> say("ارسم ما فهمته ثم سمّه.", "Draw the idea and label it.")
                        StudyLevel.STANDARD -> say("اشرح الفكرة بكلماتك، ثم اختر «اختبرني».", "Explain it in your own words, then choose Quiz me.")
                        StudyLevel.ADVANCED -> say("اقترح مثالًا مضادًا وحدد متى تصح الفكرة.", "Give a counterexample and state when the idea holds.")
                    }, canExplain = true)
            }
        }
        if (has("الخلية العصبية", "عصبون", "perceptron", "artificial neuron")) return StudyReply(say(
            "تخيّل مصباحًا يضيء إذا تجاوزت الإشارات حدًا معينًا. في العصبون الاصطناعي نعطي كل مدخل وزنًا، ثم نجمع القيم الموزونة ونضيف الانحياز ونطبّق دالة تنشيط. في نموذج العتبة، إذا كان المجموع ٧ والعتبة ٥ فالمخرج ١. ماذا يحدث لو صار المجموع ٣؟",
            "A perceptron takes inputs, multiplies each by a weight and adds a bias. A threshold converts the sum into a decision. A sum of 7 passes a threshold of 5, producing 1. What would a sum of 3 produce?"
        ))
        if (has("كوتلن", "kotlin")) return StudyReply(say(
            "افصل عملية الحساب عن الواجهة. ضع الدالة fun double(n: Int) = n * 2 في طبقة المجال، ثم استدعها من ViewModel واعرض الناتج في Compose. اختبر الدالة وحدها بالقيمة 4، وستحصل على 8.",
            "Keep arithmetic out of the UI. Define fun double(n: Int) = n * 2 in the domain layer. Call it from a ViewModel and display the result in Compose. Test double(4) independently to get 8."
        ))
        if (has("backpropagation", "الانتشار الخلفي")) return StudyReply(say(
            "نحسب الخطأ عند المخرج ثم نعود عبر الطبقات مستخدمين قاعدة السلسلة لنحسب تأثير كل وزن في الخطأ. بعدها تحدّث خوارزمية التحسين الأوزان.",
            "Calculate the loss at the output. Work backward using the chain rule to find how each weight changes the loss. An optimizer then uses these gradients to update the weights."
        ))
        if (has("تركيز", "ذاكرة", "memory", "focus")) return StudyReply(say(
            "اقرأ فقرة وأغلق الكتاب. اكتب ثلاث أفكار من الذاكرة، ثم قارنها بالنص وراجع الناقصة غدًا.",
            "Read a paragraph and close the book. Recall three ideas, check them against the text and revisit what you missed tomorrow."
        ))
        return StudyReply(say(
            "لم أجد إجابة موثوقة على الجهاز. جرّب مسألة مثل ٢٥ × ١٢، أو اطلب تمرينًا أو خطة دراسة، أو افتح درسًا واسأل عن كلمة وردت فيه.",
            "I couldn't find a reliable answer on this device. Try 25 × 12, ask for a quiz or a study plan, or open a lesson and ask about a term in it."
        ), canExplain = true)
    }
}
