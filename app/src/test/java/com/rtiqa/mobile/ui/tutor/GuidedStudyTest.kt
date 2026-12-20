package com.rtiqa.mobile.ui.tutor

import com.rtiqa.core.ai.*
import org.junit.Assert.*
import org.junit.Test

class GuidedStudyTest {
    @Test fun firstStoryCountsEveryAppleOnceInAnyOrderAndExplainsRetries() {
        var round = GuidedStudy.start(StudyPath.COUNT, StudyProgress(), true)
        assertEquals(3, round.task.left)
        assertEquals(2, round.task.right)
        assertEquals("٥", round.task.choices[round.task.correct])
        assertEquals(round, round.tap(-1).tap(5).answer(3))
        round = round.tap(2).tap(2).tap(0)
        assertEquals(listOf(2, 0), round.counted)
        val retry = round.answer(0)
        assertTrue(retry.counted.isEmpty())
        assertTrue(retry.helped)
        assertFalse(retry.solved)
        assertFalse(retry.feedback(true).contains("٥"))
        assertEquals(retry, retry.answer(0))
        val explained = retry.answer(2)
        assertTrue("٥" in explained.feedback(true))
        val solved = explained.answer(1)
        assertTrue(solved.solved)
        assertEquals(solved, solved.tap(4).answer(0).help())
    }

    @Test fun everyPathHasValidDistinctChoicesAndHintsForBothLanguages() {
        for (path in StudyPath.entries) for (ar in listOf(false, true)) for (step in 0..50) {
            val round = GuidedStudy.start(path, StudyProgress(step, step % 7), ar)
            val task = round.task
            assertEquals(3, task.choices.toSet().size)
            assertTrue(task.prompt.isNotBlank() && task.hint.isNotBlank() && task.explanation.isNotBlank())
            assertTrue(round.answer(task.correct).solved)
            assertFalse(round.help().solved)
            if (path == StudyPath.MOTION) {
                val motion = checkNotNull(task.motion)
                val speed = task.choices[task.correct].map { it.digitToInt() }.joinToString("").toInt()
                assertTrue(speed in 1..14)
                assertEquals(motion.metres, speed * motion.seconds)
            }
            if (path == StudyPath.COUNT) {
                assertTrue(task.total in 2..10)
                assertEquals(task.total, task.choices[task.correct].map { it.digitToInt() }.joinToString("").toInt())
            }
        }
    }

    @Test fun independentSuccessRaisesDifficultyAndAssistanceReducesIt() {
        var progress = StudyProgress()
        repeat(3) { progress = progress.advance(assisted = false) }
        assertEquals(1, progress.tier)
        assertEquals(0, progress.advance(assisted = true).tier)
        repeat(20) { progress = progress.advance(assisted = false) }
        assertEquals(2, progress.tier)
        assertEquals(23, progress.completed)
    }

    @Test fun aLessonAnswerThatIsAlsoACommandCanBeGraded() {
        val answer = LocalTutor.reply("practice", false, practice = Practice("practice", "p"))
        assertEquals(true, answer.grade)
    }
}
