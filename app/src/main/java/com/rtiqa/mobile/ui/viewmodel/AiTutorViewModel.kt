package com.rtiqa.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.ai.Practice
import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.network.api.TutorHistoryTurn
import com.rtiqa.mobile.data.repository.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TutorState(
    val owner: TutorOwner? = null,
    val lesson: StudyLesson? = null,
    val level: StudyLevel = StudyLevel.STANDARD,
    val turns: List<TutorTurn> = emptyList(),
    val draft: String = "",
    val busy: Boolean = false,
    val pending: String? = null,
    val issue: TutorIssue? = null,
    val cloud: Boolean = false,
    val saving: Boolean = false,
    val exercise: Practice? = null,
    val graded: Int = 0,
    val correct: Int = 0
)

class AiTutorViewModel : ViewModel() {
    private val mutable = MutableStateFlow(TutorState())
    val state = mutable.asStateFlow()
    private var ui: TutorState
        get() = mutable.value
        set(value) { mutable.value = value }

    private lateinit var repo: TutorRepository
    private var job: Job? = null
    private var cloudHistory = emptyList<TutorHistoryTurn>()
    private var generation = 0L
    private var drillNumber = 0

    fun bind(repository: TutorRepository, owner: TutorOwner) {
        repo = repository
        if (ui.owner != owner) open(owner, null)
    }

    fun selectLesson(lesson: StudyLesson?) {
        val owner = ui.owner ?: return
        if (ui.lesson != lesson) open(owner, lesson)
    }

    private fun open(owner: TutorOwner, lesson: StudyLesson?) {
        generation++
        job?.cancel()
        cloudHistory = emptyList()
        drillNumber = 0
        ui = TutorState(owner = owner, lesson = lesson)
        if (owner.signedIn) perform { snapshot ->
            // Restored text stays on device. It never populates the cloud context.
            val saved = repo.restore(owner, snapshot.lesson?.id)
            if (saved != null) snapshot.copy(turns = saved, saving = true) else snapshot
        }
    }

    private fun perform(pending: String? = null, action: suspend (TutorState) -> TutorState) {
        val start = ui
        val owner = start.owner ?: return
        if (start.busy || !repo.current(owner)) return
        val expected = ++generation
        ui = start.copy(busy = true, pending = pending, issue = null)
        job = viewModelScope.launch {
            try {
                val next = action(start.copy(issue = null))
                if (isActive && expected == generation && repo.current(owner)) ui = next
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (isActive && expected == generation) ui = start.copy(issue = TutorIssue.UNAVAILABLE)
            } finally {
                if (isActive && expected == generation) {
                    ui = if (repo.current(owner)) ui.copy(busy = false, pending = null) else TutorState()
                }
            }
        }
    }

    fun edit(value: String) {
        if (!ui.busy && value.length <= 1000) ui = ui.copy(draft = value, issue = null)
    }
    fun issue(reason: TutorIssue?) { if (!ui.busy) ui = ui.copy(issue = reason) }
    fun level(value: StudyLevel) { if (!ui.busy) ui = ui.copy(level = value, exercise = null) }
    fun setCloud(enabled: Boolean) {
        if (ui.busy) return
        cloudHistory = emptyList()
        if (!enabled) {
            ui = ui.copy(cloud = false, issue = null, exercise = null)
            return
        }
        perform { s ->
            val problem = repo.availability(checkNotNull(s.owner))
            s.copy(cloud = problem == null, issue = problem, exercise = null)
        }
    }

    fun setSaving(enabled: Boolean) {
        if (ui.owner?.signedIn != true) return
        perform { s ->
            repo.save(checkNotNull(s.owner), s.lesson?.id, if (enabled) s.turns else null)
            s.copy(saving = enabled)
        }
    }

    fun clear() {
        val previous = ui
        val owner = previous.owner ?: return
        generation++
        job?.cancel()
        cloudHistory = emptyList()
        drillNumber = 0
        ui = TutorState(owner = owner, lesson = previous.lesson, level = previous.level)
        if (owner.signedIn) perform { s ->
            try {
                repo.save(owner, previous.lesson?.id, null)
                s
            } catch (cancel: CancellationException) { throw cancel }
              catch (_: Exception) { s.copy(issue = TutorIssue.SAVE) }
        }
    }

    fun send(input: String, arabic: Boolean, online: Boolean, jpeg: String? = null) {
        val prompt = input.trim()
        if (ui.busy || prompt.isBlank() || prompt.length > 1000) return
        if (jpeg != null && (!online || !ui.cloud)) return issue(TutorIssue.IMAGE)
        perform(prompt) { s ->
            val owner = checkNotNull(s.owner)
            val result = repo.answer(TutorQuery(owner, prompt, arabic, s.lesson, s.level,
                s.exercise, drillNumber, online, s.cloud, cloudHistory, jpeg))
            val reply = result.reply
            if (reply == null) return@perform s.copy(draft = prompt, issue = result.issue)
            if (reply.practice != null && reply.practice != s.exercise) drillNumber++
            val pair = TutorTurn(prompt, reply.text, result.cloud, jpeg != null)
            val updated = (s.turns + pair).takeLast(40)
            var reason = result.issue
            if (s.saving && !pair.image) {
                try { repo.save(owner, s.lesson?.id, updated) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { reason = TutorIssue.SAVE }
            }
            if (result.cloud && !pair.image) {
                cloudHistory = (cloudHistory + TutorHistoryTurn(prompt.take(500), reply.text.take(900))).takeLast(3)
            } else {
                cloudHistory = emptyList()
            }
            val graded = s.graded + if (reply.grade != null) 1 else 0
            val correct = s.correct + if (reply.grade == true) 1 else 0
            val nextLevel = when {
                reply.grade == false -> StudyLevel.entries[(s.level.ordinal - 1).coerceAtLeast(0)]
                reply.grade == true && correct % 3 == 0 -> StudyLevel.entries[(s.level.ordinal + 1).coerceAtMost(2)]
                else -> s.level
            }
            s.copy(turns = updated, draft = "", exercise = reply.practice, issue = reason,
                cloud = result.cloud, correct = correct, graded = graded, level = nextLevel)
        }
    }
}
