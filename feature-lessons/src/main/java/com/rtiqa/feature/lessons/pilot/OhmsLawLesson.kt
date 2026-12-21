package com.rtiqa.feature.lessons.pilot

import com.rtiqa.feature.lessons.LessonCheckpointQuestion
import com.rtiqa.feature.lessons.LessonConceptStep
import com.rtiqa.feature.lessons.LessonInteractivePayload

internal val ohmsLawPrediction = LessonCheckpointQuestion(
    questionAr = "إذا ضاعفنا الجهد على مقاومة ثابتة، فماذا يحدث لشدة التيار؟",
    questionEn = "If you double the voltage across a fixed resistor, what happens to the current?",
    optionsAr = listOf("ينخفض إلى النصف", "يبقى كما هو", "يتضاعف"),
    optionsEn = listOf("It halves", "It stays the same", "It doubles"),
    correctIndex = 2
)

internal val ohmsLawLesson = LessonInteractivePayload(
    summaryAr = "يربط قانون أوم بين الجهد (V) وشدة التيار (I) والمقاومة (R) في مقاومة أومية ثابتة الحرارة.",
    summaryEn = "Ohm’s law relates voltage (V), current (I), and resistance (R) in an ohmic resistor at constant temperature.",
    steps = listOf(
        LessonConceptStep(
            titleAr = "عند ثبات المقاومة",
            titleEn = "Hold resistance steady",
            bodyAr = "عند رفع الجهد من ٤ إلى ٨ فولت مع مقاومة ٤ أوم، ارتفع التيار من ١ إلى ٢ أمبير. مضاعفة الجهد تضاعف التيار.",
            bodyEn = "At 4 ohms, raising the voltage from 4 to 8 volts raised the current from 1 to 2 amps. Doubling voltage doubles the current."
        ),
        LessonConceptStep(
            titleAr = "عند ثبات الجهد",
            titleEn = "Hold voltage steady",
            bodyAr = "عند رفع المقاومة من ٤ إلى ٨ أوم مع جهد ٨ فولت، انخفض التيار من ٢ إلى ١ أمبير. مضاعفة المقاومة تنصّف التيار.",
            bodyEn = "At 8 volts, raising the resistance from 4 to 8 ohms lowered the current from 2 to 1 amp. Doubling resistance halves the current."
        )
    ),
    takeawaysAr = listOf("غيّر عاملًا واحدًا في كل تجربة، ثم قارن القراءتين.", "لحساب شدة التيار بالأمبير، اقسم الجهد بالفولت على المقاومة بالأوم."),
    takeawaysEn = listOf("Change one variable at a time, then compare the two readings.", "To find current in amperes, divide voltage in volts by resistance in ohms."),
    checkpoints = listOf(
        LessonCheckpointQuestion(
            questionAr = "جهد الدائرة ٦ فولت ومقاومتها ٣ أوم. ما شدة التيار؟",
            questionEn = "The circuit has 6 volts across a 3-ohm resistor. What current flows?",
            optionsAr = listOf("٠٫٥ أمبير", "٢ أمبير", "١٨ أمبير"),
            optionsEn = listOf("0.5 amps", "2 amps", "18 amps"),
            correctIndex = 1,
            hintAr = "ضع الجهد في البسط والمقاومة في المقام.",
            hintEn = "Put voltage on top and resistance underneath.",
            explanationAr = "نقسم ٦ فولت على ٣ أوم فنحصل على ٢ أمبير.",
            explanationEn = "6 volts divided by 3 ohms gives 2 amps."
        ),
        LessonCheckpointQuestion(
            questionAr = "إذا بقي الجهد ثابتًا وتضاعفت المقاومة، فكيف يتغير التيار؟",
            questionEn = "At a fixed voltage, what happens to the current when resistance doubles?",
            optionsAr = listOf("ينخفض إلى النصف", "يتضاعف", "يبقى كما هو"),
            optionsEn = listOf("It halves", "It doubles", "It stays the same"),
            correctIndex = 0,
            hintAr = "تذكّر كيف تغيّرت القراءة في التجربة الثانية.",
            hintEn = "Think back to the reading in the second experiment.",
            explanationAr = "المقاومة هي المقام. مضاعفتها مع ثبات الجهد تنصّف التيار.",
            explanationEn = "Resistance is in the denominator. At a fixed voltage, doubling it halves the current."
        ),
        LessonCheckpointQuestion(
            questionAr = "تريد تيارًا شدته ٢ أمبير من بطارية جهدها ١٢ فولت. أي مقاومة تختار؟",
            questionEn = "You want 2 amps from a 12-volt battery. Which resistor should you choose?",
            optionsAr = listOf("٢٤ أوم", "١٠ أوم", "٦ أوم"),
            optionsEn = listOf("24 ohms", "10 ohms", "6 ohms"),
            correctIndex = 2,
            hintAr = "أي قيمة للمقاومة تجعل ناتج قسمة ١٢ عليها يساوي ٢؟",
            hintEn = "Which resistance gives 2 when you divide 12 by it?",
            explanationAr = "المقاومة تساوي الجهد مقسومًا على التيار. قسمة ١٢ فولت على ٢ أمبير تعطينا ٦ أوم.",
            explanationEn = "Resistance is voltage divided by current. 12 volts divided by 2 amps gives 6 ohms."
        )
    )
)

internal data class CircuitReading(val voltage: Int, val resistance: Int) {
    val current: Double get() = voltage.toDouble() / resistance
}

internal enum class OhmsLawTrial(val minimum: Int, val initial: Int, val target: Int) {
    VOLTAGE(0, 4, 8),
    RESISTANCE(2, 4, 8);

    val allowedValues = minimum..12 step 2

    fun measure(value: Int): CircuitReading = when (this) {
        VOLTAGE -> CircuitReading(voltage = value, resistance = 4)
        RESISTANCE -> CircuitReading(voltage = 8, resistance = value)
    }
}
