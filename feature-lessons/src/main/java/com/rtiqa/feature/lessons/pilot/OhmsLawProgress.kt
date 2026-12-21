package com.rtiqa.feature.lessons.pilot

internal enum class OhmsLawPage(val step: Int) {
    PREDICT(1), VOLTAGE(2), RESISTANCE(2), EXPLAIN(3), CHECK(4), RESULTS(4)
}

/** Local checkpoints. The catalogue's course progress and grades are independent of this attempt. */
internal data class OhmsLawProgress(
    val page: OhmsLawPage = OhmsLawPage.PREDICT,
    val prediction: Int = -1,
    val answers: List<Int> = emptyList(),
    val showingFeedback: Boolean = false
) {
    val questionIndex: Int get() = answers.size - if (showingFeedback) 1 else 0

    val score: Int get() = answers.zip(ohmsLawLesson.checkpoints).count { (answer, question) ->
        answer == question.correctIndex
    }

    fun encode(): String = listOf(page.name, prediction, showingFeedback, answers.joinToString(","))
        .joinToString("|")

    companion object {
        fun decode(value: String): OhmsLawProgress {
            val fields = value.split('|')
            if (fields.size != 4) return OhmsLawProgress()
            val page = OhmsLawPage.entries.firstOrNull { it.name == fields[0] } ?: return OhmsLawProgress()
            val prediction = fields[1].toIntOrNull() ?: return OhmsLawProgress()
            val feedback = fields[2].toBooleanStrictOrNull() ?: return OhmsLawProgress()
            val answers = if (fields[3].isEmpty()) emptyList() else
                fields[3].split(',').map { it.toIntOrNull() ?: return OhmsLawProgress() }
            val questions = ohmsLawLesson.checkpoints
            if (answers.size > questions.size || answers.zip(questions).any { (answer, question) ->
                    answer !in question.optionsAr.indices
                }) return OhmsLawProgress()

            val valid = when (page) {
                OhmsLawPage.PREDICT -> prediction == -1 && answers.isEmpty() && !feedback
                OhmsLawPage.VOLTAGE, OhmsLawPage.RESISTANCE, OhmsLawPage.EXPLAIN ->
                    answers.isEmpty() && !feedback
                OhmsLawPage.CHECK -> if (feedback) answers.isNotEmpty() else answers.size < questions.size
                OhmsLawPage.RESULTS -> answers.size == questions.size && !feedback
            }
            if (!valid || (page != OhmsLawPage.PREDICT && prediction !in ohmsLawPrediction.optionsAr.indices)) {
                return OhmsLawProgress()
            }
            return OhmsLawProgress(page, prediction, answers, feedback)
        }
    }
}
