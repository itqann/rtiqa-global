package com.rtiqa.mobile.ui.tutor

import com.rtiqa.core.ai.*
import com.rtiqa.mobile.data.repository.*
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TutorFlowTest {
    private val learner = TutorOwner("a", "session-a", "org-a")
    internal class Gateway(override val model: com.rtiqa.mobile.data.tutor.TutorModel? = null) : TutorRepository {
        val requests = mutableListOf<ExerciseRequest>()
        val scores = mutableMapOf<Triple<TutorOwner, Boolean, StudyPath>, StudyProgress>()
        var stored: List<TutorTurn>? = null
        var waiting = false
        var failure: TutorIssue? = null
        var failedSave = false
        override fun current(owner: TutorOwner) = true
        override suspend fun exercise(request: ExerciseRequest): TutorResult {
            requests += request
            if (waiting) delay(1000)
            failure?.let { return TutorResult(null, issue = it) }
            return TutorResult(StudyReply("One plus two", Practice("3", "Count up")), cloud = true)
        }
        override fun progress(owner: TutorOwner, ar: Boolean, path: StudyPath, write: StudyProgress?): StudyProgress {
            if (failedSave) error("Storage unavailable")
            val key = Triple(owner, ar, path)
            if (write != null) scores[key] = write
            return scores[key] ?: StudyProgress()
        }
        override suspend fun restore(owner: TutorOwner, lessonId: String?): List<TutorTurn>? = stored
        override suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?) { stored = turns }
    }

    @Test fun chatHistoryAndAnswersAreNeverPartOfExerciseRequests() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val api = Gateway()
            val vm = AiTutorViewModel(dispatcher)
            api.stored = listOf(TutorTurn("private", "earlier", true))
            vm.bind(api, learner)
            advanceUntilIdle()
            assertEquals("private", vm.state.value.turns.single().question)
            repeat(5) { i ->
                vm.send("Question $i", false)
                vm.send("duplicate", false)
                advanceUntilIdle()
            }
            assertEquals(6, api.stored!!.size)
            assertTrue(api.requests.isEmpty())
            vm.edit("unfinished")
            vm.requestExercise(false)
            assertTrue(api.requests.isEmpty())
            vm.edit("")
            vm.requestExercise(false)
            vm.requestExercise(false)
            advanceUntilIdle()
            assertEquals(ExerciseRequest(learner, false, StudyLevel.STANDARD, null), api.requests.single())
            assertTrue(vm.state.value.turns.last().cloud)
            vm.send("٣", true)
            advanceUntilIdle()
            assertEquals(1, vm.state.value.correct)
            assertFalse(vm.state.value.turns.last().cloud)
            assertEquals(1, api.requests.size)
            vm.clear()
            advanceUntilIdle()
            assertNull(api.stored)
            assertTrue(vm.state.value.turns.isEmpty())
            vm.selectLesson(StudyLesson("a", "Title", "Private lesson text"))
            advanceUntilIdle()
            vm.requestExercise(true)
            advanceUntilIdle()
            assertEquals(ExerciseRequest(learner, true, StudyLevel.STANDARD, "a"), api.requests.last())
            assertFalse(api.requests.last().toString().contains("Private"))
        } finally { Dispatchers.resetMain() }
    }

    @Test fun publicFailureGivesLocalPracticeButSchoolDenialIsNotReplayed() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val api = Gateway()
            val vm = AiTutorViewModel()
            vm.bind(api, learner)
            advanceUntilIdle()
            api.failure = TutorIssue.OFFLINE
            vm.requestExercise(true)
            advanceUntilIdle()
            assertEquals(TutorIssue.OFFLINE, vm.state.value.issue)
            assertNotNull(vm.state.value.exercise)
            assertFalse(vm.state.value.turns.single().cloud)
            vm.selectLesson(StudyLesson("a", "Title", "Lesson content"))
            advanceUntilIdle()
            api.failure = TutorIssue.BLOCKED
            vm.requestExercise(true)
            advanceUntilIdle()
            assertEquals(TutorIssue.BLOCKED, vm.state.value.issue)
            assertTrue(vm.state.value.turns.isEmpty())
            assertNull(vm.state.value.exercise)
            assertEquals(2, api.requests.size)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun guidedProgressIsScopedAndDoesNotNeedANetworkOrChatHistory() {
        val api = Gateway()
        val guest = TutorOwner(null, null, null)
        val vm = AiTutorViewModel()
        vm.bind(api, guest)
        vm.startGuided(StudyPath.COUNT, true)
        vm.choose(1)
        vm.choose(1)
        assertEquals(1, vm.state.value.guided!!.progress.completed)
        val next = AiTutorViewModel()
        next.bind(api, guest)
        next.startGuided(StudyPath.COUNT, false)
        assertEquals(0, next.state.value.guided!!.progress.completed)
        next.startGuided(StudyPath.STORY, true)
        assertEquals(0, next.state.value.guided!!.progress.completed)
        next.startGuided(StudyPath.COUNT, true)
        assertEquals(1, next.state.value.guided!!.progress.completed)
        next.restartGuided()
        assertEquals(0, next.state.value.guided!!.progress.completed)
        api.failedSave = true
        next.choose(1)
        assertTrue(next.state.value.guided!!.unsaved)
        assertTrue(next.state.value.guided!!.round.solved)
        assertTrue(api.requests.isEmpty())
        assertNull(api.stored)
    }

    @Test fun switchingAccountCancelsInFlightQuestionAndDraft() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val api = Gateway()
            val vm = AiTutorViewModel()
            vm.bind(api, learner)
            advanceUntilIdle()
            vm.startGuided(StudyPath.STORY, true)
            vm.exitGuided()
            api.waiting = true
            vm.requestExercise(true)
            runCurrent()
            assertTrue(vm.state.value.busy)
            vm.bind(api, TutorOwner("b", "session-b", "org-b"))
            advanceUntilIdle()
            assertTrue(vm.state.value.turns.isEmpty())
            assertEquals("", vm.state.value.draft)
            assertNull(vm.state.value.pending)
            vm.edit("private draft")
            vm.startGuided(StudyPath.COUNT, false)
            vm.bind(api, learner)
            advanceUntilIdle()
            assertEquals("", vm.state.value.draft)
            assertNull(vm.state.value.guided)
            assertFalse(vm.state.value.busy)
        } finally { Dispatchers.resetMain() }
    }
}
