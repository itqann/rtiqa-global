package com.rtiqa.mobile.ui.tutor

import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.ai.StudyReply
import com.rtiqa.mobile.data.repository.*
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TutorFlowTest {
    private val learner = TutorOwner("a", "session-a", "org-a")
    private class Gateway : TutorRepository {
        val requests = mutableListOf<TutorQuery>()
        var stored: List<TutorTurn>? = null
        var waiting = false
        override fun current(owner: TutorOwner) = true
        override suspend fun availability(owner: TutorOwner): TutorIssue? = null
        override suspend fun answer(q: TutorQuery): TutorResult {
            requests += q
            if (waiting) delay(1000)
            return TutorResult(StudyReply("Answer"), cloud = q.share)
        }
        override suspend fun restore(owner: TutorOwner, lessonId: String?) = stored
        override suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?) { stored = turns }
    }

    @Test fun consentHistoryAndResetAreScoped() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val api = Gateway()
            val vm = AiTutorViewModel()
            api.stored = listOf(TutorTurn("private", "earlier", true))
            vm.bind(api, learner)
            advanceUntilIdle()
            assertEquals("private", vm.state.value.turns.single().question)
            assertFalse(vm.state.value.cloud)
            vm.setCloud(true)
            advanceUntilIdle()
            repeat(5) { i ->
                vm.send("Question $i", false, true)
                vm.send("duplicate", false, true)
                advanceUntilIdle()
            }
            assertEquals(5, api.requests.size)
            assertTrue(api.requests.first().history.isEmpty())
            assertEquals(3, api.requests.last().history.size)
            assertFalse(api.requests.last().history.any { it.question == "private" })
            vm.send("photo", false, true, "image")
            advanceUntilIdle()
            assertFalse(api.stored.orEmpty().any { it.image })
            vm.clear()
            advanceUntilIdle()
            assertNull(api.stored)
            assertTrue(vm.state.value.turns.isEmpty())
            assertFalse(vm.state.value.cloud)
            vm.selectLesson(StudyLesson("a", "Title", "Content"))
            advanceUntilIdle()
            vm.send("summary", false, false)
            advanceUntilIdle()
            assertEquals("a", api.requests.last().lesson?.id)
            assertFalse(api.requests.last().share)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun switchingAccountCancelsInFlightQuestionAndDraft() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val api = Gateway()
            val vm = AiTutorViewModel()
            vm.bind(api, learner)
            advanceUntilIdle()
            vm.edit("private")
            api.waiting = true
            vm.send("private", true, true)
            runCurrent()
            assertTrue(vm.state.value.busy)
            vm.bind(api, TutorOwner("b", "session-b", "org-b"))
            advanceUntilIdle()
            assertTrue(vm.state.value.turns.isEmpty())
            assertEquals("", vm.state.value.draft)
            assertNull(vm.state.value.pending)
            assertFalse(vm.state.value.busy)
        } finally { Dispatchers.resetMain() }
    }
}
