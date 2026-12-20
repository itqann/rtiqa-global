package com.rtiqa.mobile.ui.tutor

import com.rtiqa.core.ai.*
import org.junit.Assert.*
import org.junit.Test

class LocalTutorTest {
    private val lesson = StudyLesson("lesson", "Water", "Evaporation turns liquid water into vapor. Cooling causes condensation.")

    @Test fun guidedMathInBothScripts() {
        for (prompt in listOf("٢٥ × ١٢", "۲۵ × ۱۲", "كم حاصل ضرب 25 × 12؟", "What is 25 times 12?")) {
            val text = LocalTutor.reply(prompt, true).text
            assertTrue(text, "25 × 12 = 300" in text && "250 + 50" in text)
        }
        assertTrue("0.3" in LocalTutor.reply("٠٫١ + ٠٫٢", true).text)
        assertTrue("= -2" in LocalTutor.reply("3 - 5", false).text)
        assertTrue("≈" in LocalTutor.reply("1 / 3", false).text)
        assertTrue("undefined" in LocalTutor.reply("5 ÷ 0", false).text)
        assertTrue("لم أجد" in LocalTutor.reply("2 + 2 × 5", true).text)
    }

    @Test fun lessonRetrievalAndFillInPractice() {
        val response = LocalTutor.reply("What is condensation?", false, lesson).text
        assertTrue("Cooling causes condensation" in response)
        assertFalse("Evaporation" in response)
        val exercise = LocalTutor.reply("Quiz me", false, lesson)
        val target = checkNotNull(exercise.practice)
        assertTrue("____" in exercise.text)
        assertFalse(exercise.text.contains(target.expected))
        assertEquals(true, LocalTutor.reply(target.expected.lowercase(), false, lesson, practice = target).grade)
        assertTrue("Evaporation" in LocalTutor.reply("Summarize the lesson", false, lesson).text)
        assertTrue("لم أجد" in LocalTutor.reply("المريخ", true, lesson).text)
    }

    @Test fun feedbackDoesNotRevealAnswerUntilSecondMiss() {
        val quiz = LocalTutor.reply("اختبرني", true, level = StudyLevel.PRIMARY)
        val practice = checkNotNull(quiz.practice)
        assertEquals("5", practice.expected)
        val wrong = LocalTutor.reply("٧", true, practice = practice)
        assertNull(wrong.grade)
        assertEquals(1, wrong.practice?.attempts)
        assertEquals(false, LocalTutor.reply("٧", true, practice = wrong.practice).grade)
        assertEquals(true, LocalTutor.reply("٥", true, practice = wrong.practice).grade)
        assertTrue("×" in LocalTutor.reply("Quiz me", false, level = StudyLevel.ADVANCED).text)
    }

    @Test fun previousSuggestionRegressions() {
        assertTrue("وزن" in LocalTutor.reply("شرح الخلية العصبية الاصطناعية ببساطة", true).text)
        assertTrue("ViewModel" in LocalTutor.reply("كيف أكتب كود كوتلن مع الهيكلية النظيفة؟", true).text)
        assertTrue("١٤" in LocalTutor.reply("أنشئ لي خطة دراسية لمدة أسبوعين", true).text)
        assertTrue("threshold" in LocalTutor.reply("Explain Perceptrons in 3 simple points", false).text)
        assertTrue("chain rule" in LocalTutor.reply("How does Backpropagation calculate gradients?", false).text)
        assertTrue("day 7" in LocalTutor.reply("Two-week study plan", false).text)
    }
}
