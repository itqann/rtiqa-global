package com.rtiqa.mobile.ui.tournaments

import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.NetworkLogicCup
import com.rtiqa.core.network.api.NetworkLogicCupAction
import com.rtiqa.core.network.api.LogicCupApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.Response

data class TournamentsUiState(
    val owner: String? = null,
    val cup: NetworkLogicCup? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val answers: Map<String, Int> = emptyMap(),
    val questionIndex: Int = 0,
    val localDeadline: Long? = null,
    val localTransition: Long? = null,
    val pendingSubmission: Boolean = false
)

class TournamentsViewModel(
    private val saved: SavedStateHandle,
    private val api: LogicCupApi? = RetrofitNetworkClient.activeLogicCupApi,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime
) : ViewModel() {
    // Navigation's default factory supplies this constructor and restores its SavedStateHandle.
    constructor(saved: SavedStateHandle) : this(saved, RetrofitNetworkClient.activeLogicCupApi)

    private var owner: String? = null
    private var entered = false
    private val state = MutableStateFlow(TournamentsUiState())
    val uiState = state.asStateFlow()

    fun enter(account: String?) {
        if (entered && owner == account) {
            refresh()
            return
        }
        requestJob?.cancel()
        entered = true
        owner = account
        if (saved.get<String>("owner") != account) clearDraft()
        saved["owner"] = account
        state.value = TournamentsUiState(owner = account)
        refresh()
    }

    fun refresh() = runRequest { load(it) }

    fun register() = action { registerForLogicCup() }

    fun start() = action { startLogicCup() }

    fun selectAnswer(questionId: String, optionIndex: Int) {
        val current = state.value
        if (current.busy || current.pendingSubmission || (current.localDeadline ?: 0) <= elapsed()) return
        val answers = current.answers + (questionId to optionIndex)
        saved["answers"] = Bundle().apply { answers.forEach { (id, option) -> putInt(id, option) } }
        state.update { it.copy(answers = answers) }
    }

    fun selectQuestion(index: Int) {
        if (index !in state.value.cup?.questions.orEmpty().indices) return
        saved["questionIndex"] = index
        state.update { it.copy(questionIndex = index) }
    }

    fun submit() {
        val current = state.value
        if (current.busy || current.answers.isEmpty()) return
        saved["pending"] = true
        state.update { it.copy(pendingSubmission = true) }
        action { submitLogicCup(current.answers) }
    }

    private fun action(request: suspend LogicCupApi.() -> Response<NetworkLogicCupAction>) =
        runRequest { service ->
            val response = service.request()
            currentCoroutineContext().ensureActive()
            val result = response.requiredBody().status
            if (result != "OK") {
                saved["pending"] = false
                state.update { it.copy(pendingSubmission = false) }
            }
            load(service)
            if (result != "OK") state.update { it.copy(error = result) }
        }

    private suspend fun load(service: LogicCupApi) {
        val cup = service.getLogicCup().requiredBody()
        currentCoroutineContext().ensureActive()
        val active = cup.participantStatus == "IN_PROGRESS" && cup.eligibility == "OK"
        val attempt = cup.id?.let { id -> cup.startedAt?.let { "$id:$it" } }
        if (!active || saved.get<String>("attempt") != attempt) clearDraft()
        if (active) saved["attempt"] = attempt

        val receivedAt = elapsed()
        val serverTime = cup.serverTime
        fun localTime(serverTimestamp: Long?): Long? =
            if (serverTimestamp == null || serverTime == null) null
            else receivedAt + (serverTimestamp - serverTime).coerceAtLeast(0)

        val answers = saved.get<Bundle>("answers")
        val phaseChange = when (cup.status) {
            "UPCOMING" -> cup.startsAt
            "ACTIVE" -> cup.endsAt?.minus(cup.durationMinutes * 60_000L)?.plus(1)
            "FINISHING" -> cup.endsAt
            else -> null
        }
        state.update {
            it.copy(
                cup = cup,
                answers = answers?.let { draft -> draft.keySet().associateWith(draft::getInt) }.orEmpty(),
                questionIndex = saved.get<Int>("questionIndex") ?: 0,
                localDeadline = localTime(cup.deadline),
                localTransition = localTime(phaseChange),
                pendingSubmission = saved.get<Boolean>("pending") == true
            )
        }
    }

    private fun clearDraft() {
        saved.remove<String>("attempt")
        saved.remove<Bundle>("answers")
        saved.remove<Int>("questionIndex")
        saved.remove<Boolean>("pending")
    }

    private var requestGeneration = 0
    private var requestJob: Job? = null

    private fun runRequest(block: suspend (LogicCupApi) -> Unit) {
        if (state.value.busy) return
        val generation = ++requestGeneration
        state.update { it.copy(busy = true, error = null) }
        requestJob = viewModelScope.launch {
            try {
                block(checkNotNull(api))
            } catch (e: CancellationException) {
                throw e
            } catch (e: CupRequestException) {
                if (generation == requestGeneration) state.update { it.copy(error = e.code) }
            } catch (_: Exception) {
                if (generation == requestGeneration) state.update { it.copy(error = "TRY_AGAIN") }
            } finally {
                if (generation == requestGeneration) state.update { it.copy(busy = false) }
            }
        }
    }

    private fun <T> Response<T>.requiredBody(): T = body()?.takeIf { isSuccessful }
        ?: throw CupRequestException(if (code() == 401) "SIGN_IN" else "TRY_AGAIN")

    private class CupRequestException(val code: String) : Exception()
}
