package com.rtiqa.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.ai.StudyGeneration
import com.rtiqa.mobile.data.tutor.TutorModel
import com.rtiqa.core.ai.Practice
import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.ai.GuidedRound
import com.rtiqa.core.ai.GuidedStudy
import com.rtiqa.core.ai.LocalTutor
import com.rtiqa.core.ai.StudyPath
import com.rtiqa.core.ai.StudyProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val guided: GuidedSession? = null,
    val modelEnabled: Boolean = false,
    val saving: Boolean = false,
    val exercise: Practice? = null,
    val graded: Int = 0,
    val correct: Int = 0
)

data class GuidedSession(
    val path: StudyPath,
    val ar: Boolean,
    val progress: StudyProgress,
    val round: GuidedRound = GuidedStudy.start(path, progress, ar),
    val unsaved: Boolean = false
)

class AiTutorViewModel(private val compute: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default) : ViewModel() {
    private val mutable = MutableStateFlow(TutorState())
    val state = mutable.asStateFlow()
    private var ui: TutorState
        get() = mutable.value
        set(value) { mutable.value = value }

    private lateinit var repo: TutorRepository
    val model: TutorModel? get() = if (::repo.isInitialized) repo.model else null
    private var transfer: Job? = null
    private var job: Job? = null
    private var generation = 0L
    private var drillNumber = 0

    fun bind(repository: TutorRepository, owner: TutorOwner) {
        repo = repository
        if (ui.owner != owner) {
            transfer?.cancel()
            open(owner, null)
        }
    }

    fun selectLesson(lesson: StudyLesson?) {
        val owner = ui.owner ?: return
        if (ui.lesson != lesson) open(owner, lesson) else exitGuided()
    }

    private fun open(owner: TutorOwner, lesson: StudyLesson?) {
        generation++
        job?.cancel()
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
    fun startGuided(path: StudyPath, ar: Boolean) {
        val owner = ui.owner ?: return
        if (ui.busy || !repo.current(owner)) return
        val saved = runCatching { repo.progress(owner, ar, path) }.getOrNull()
        ui = ui.copy(guided = GuidedSession(path, ar, saved ?: StudyProgress(), unsaved = saved == null))
    }

    fun exitGuided() { ui = ui.copy(guided = null) }

    fun tap(index: Int) = updateRound { it.tap(index) }
    fun help() = updateRound { it.help() }
    fun choose(index: Int) = updateRound { it.answer(index) }

    private fun updateRound(change: (GuidedRound) -> GuidedRound) {
        val game = ui.guided ?: return
        val owner = ui.owner ?: return
        if (game.round.solved || !repo.current(owner)) return
        val next = change(game.round)
        if (next == game.round) return
        ui = ui.copy(guided = if (next.solved) {
            val progress = game.progress.advance(next.helped)
            val saved = runCatching { repo.progress(owner, game.ar, game.path, progress) }.isSuccess
            game.copy(round = next, progress = progress, unsaved = !saved)
        } else game.copy(round = next))
    }

    fun nextGuided() {
        val game = ui.guided ?: return
        if (game.round.solved) ui = ui.copy(guided = game.copy(
            round = GuidedStudy.start(game.path, game.progress, game.ar)))
    }

    fun restartGuided() {
        val game = ui.guided ?: return
        val owner = ui.owner ?: return
        val reset = StudyProgress()
        val saved = runCatching { repo.progress(owner, game.ar, game.path, reset) }.isSuccess
        ui = ui.copy(guided = GuidedSession(game.path, game.ar, reset, unsaved = !saved))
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

    fun enableModel(value: Boolean) {
        if (!ui.busy) ui = ui.copy(modelEnabled = value && model?.status?.value?.installed == true, issue = null)
    }

    fun installModel(source: android.net.Uri?) {
        val pack = model ?: return
        if (ui.busy || transfer?.isActive == true || pack.status.value.installed) return
        transfer = viewModelScope.launch { pack.install(source) }
    }

    fun stopTransfer() { transfer?.cancel() }

    fun removeModel() {
        val pack = model ?: return
        if (ui.busy || transfer?.isActive == true) return
        enableModel(false)
        transfer = viewModelScope.launch { pack.remove() }
    }

    fun stopAnswer() {
        if (ui.pending == null) return
        generation++
        job?.cancel()
        ui = ui.copy(busy = false, pending = null)
    }

    fun send(input: String, arabic: Boolean) {
        val prompt = input.trim()
        if (ui.busy || ui.guided != null || prompt.isBlank() || prompt.length > 1000) return
        perform(prompt) { s ->
            val reply = withContext(compute) {
                LocalTutor.reply(prompt, arabic, s.lesson, s.level, s.exercise, drillNumber)
            }
            val pack = model
            if (!s.modelEnabled || !reply.canExplain || pack == null || s.exercise != null) {
                return@perform append(s, prompt, TutorResult(reply))
            }
            val inputForModel = withContext(compute) {
                StudyGeneration.prepare(prompt, arabic, s.level, s.lesson)
            } ?: return@perform s.copy(draft = prompt, issue = TutorIssue.SUBJECT)
            val explanation = try {
                pack.answer(inputForModel, arabic)
            } catch (cancel: CancellationException) { throw cancel }
              catch (_: Exception) { null }
            if (explanation == null) {
                return@perform s.copy(draft = prompt, issue = TutorIssue.MODEL,
                    modelEnabled = pack.status.value.installed)
            }
            val answer = com.rtiqa.core.ai.StudyReply(explanation)
            append(s, prompt, TutorResult(answer, generated = true))
        }
    }

    // A deliberate single request. There is no persistent sharing mode for later messages.
    fun requestExercise(arabic: Boolean) {
        if (ui.busy || ui.guided != null || ui.draft.isNotBlank()) return
        val prompt = when {
            ui.lesson != null -> if (arabic) "مراجعة من المدرسة" else "School review"
            else -> if (arabic) "تمرين اليوم" else "Daily exercise"
        }
        perform(prompt) { s ->
            val result = repo.exercise(ExerciseRequest(checkNotNull(s.owner), arabic, s.level, s.lesson?.id))
            if (result.reply == null) {
                if (result.issue in setOf(TutorIssue.OFFLINE, TutorIssue.UNAVAILABLE) && s.lesson == null) {
                    val alternative = LocalTutor.reply("Quiz me", arabic, level = s.level, turn = drillNumber)
                    append(s, prompt, TutorResult(alternative, issue = result.issue))
                } else s.copy(issue = result.issue ?: TutorIssue.UNAVAILABLE)
            } else append(s, prompt, result)
        }
    }

    private suspend fun append(s: TutorState, prompt: String, result: TutorResult): TutorState {
        val reply = checkNotNull(result.reply)
        val practice = reply.practice
        if (practice != null && s.exercise?.expected != practice.expected) drillNumber++
        val updated = (s.turns + TutorTurn(prompt, reply.text, result.cloud, result.generated)).takeLast(40)
        var reason = result.issue
        if (s.saving) {
            try { repo.save(checkNotNull(s.owner), s.lesson?.id, updated) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { reason = TutorIssue.SAVE }
        }
        val graded = s.graded + if (reply.grade != null) 1 else 0
        val correct = s.correct + if (reply.grade == true) 1 else 0
        val nextLevel = when {
            reply.grade == false -> StudyLevel.entries[(s.level.ordinal - 1).coerceAtLeast(0)]
            reply.grade == true && correct % 3 == 0 -> StudyLevel.entries[(s.level.ordinal + 1).coerceAtMost(2)]
            else -> s.level
        }
        return s.copy(turns = updated, draft = "", exercise = reply.practice, issue = reason,
            correct = correct, graded = graded, level = nextLevel)
    }
}
