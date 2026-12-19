package com.rtiqa.mobile.data.repository

import com.rtiqa.core.ai.LocalTutor
import com.rtiqa.core.ai.Practice
import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.ai.StudyReply
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.network.api.NetworkAiGenerateRequest
import com.rtiqa.core.network.api.TutorHistoryTurn
import com.rtiqa.core.network.api.TutorSession
import com.rtiqa.core.network.session.RestSessionStoreImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

data class TutorOwner(val user: String?, val session: String?, val org: String?) {
    val signedIn get() = !user.isNullOrBlank() && !session.isNullOrBlank()
    override fun toString() = "TutorOwner(redacted)"
}

enum class TutorIssue { SIGN_IN, UNAVAILABLE, OFFLINE, LIMIT, BLOCKED, INVALID, SAVE, IMAGE, SPEECH }

data class TutorTurn(val question: String, val answer: String, val cloud: Boolean, val image: Boolean = false) {
    override fun toString() = "TutorTurn(redacted)"
}
data class TutorResult(val reply: StudyReply?, val cloud: Boolean = false, val issue: TutorIssue? = null)

data class TutorQuery(
    val owner: TutorOwner, val prompt: String, val arabic: Boolean, val lesson: StudyLesson?,
    val level: StudyLevel, val practice: Practice?, val number: Int, val online: Boolean,
    val share: Boolean, val history: List<TutorHistoryTurn>, val jpeg: String?
) {
    override fun toString() = "TutorQuery(redacted)"
}

interface TutorRepository {
    fun current(owner: TutorOwner): Boolean
    suspend fun availability(owner: TutorOwner): TutorIssue?
    suspend fun answer(q: TutorQuery): TutorResult
    suspend fun restore(owner: TutorOwner, lessonId: String?): List<TutorTurn>?
    suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?)
}

/** Never dispatch a local question, restored transcript or guest message to a provider. */
class AiRepository(private val app: AppDiContainer) : TutorRepository {
    private val sessions get() = app.restSessionStore
    private val encrypted get() = app.coreDiContainer.securityManager
    private val key = RestSessionStoreImpl.TUTOR_HISTORY_KEY

    override fun current(owner: TutorOwner): Boolean = synchronized(sessions) {
        owner.session == sessions.getSessionId() && owner.org == sessions.getActiveOrganizationId() &&
            (if (owner.signedIn) sessions.matchesOwner() && owner.user == encrypted.getEncryptedString("user_id")
            else owner.session == null && owner.user == null)
    }

    private fun tag(owner: TutorOwner) = TutorSession(checkNotNull(owner.session), owner.org)

    override suspend fun availability(owner: TutorOwner): TutorIssue? = withContext(Dispatchers.IO) {
        if (!owner.signedIn || !current(owner) || sessions.getSessionToken() == null) return@withContext TutorIssue.SIGN_IN
        try {
            val response = withTimeoutOrNull(5500L) { app.apiService.tutorAvailability(tag(owner)) }
                ?: return@withContext TutorIssue.OFFLINE
            if (response.isSuccessful && response.body()?.available == true && current(owner)) null
            else issue(response.code())
        } catch (e: CancellationException) { throw e }
          catch (_: java.io.IOException) { TutorIssue.OFFLINE }
          catch (_: Exception) { TutorIssue.UNAVAILABLE }
    }

    override suspend fun answer(q: TutorQuery): TutorResult = withContext(Dispatchers.IO) {
        check(current(q.owner))
        fun local(reason: TutorIssue? = null): TutorResult {
            if (q.jpeg != null) return TutorResult(null, issue = reason ?: TutorIssue.IMAGE)
            return TutorResult(LocalTutor.reply(q.prompt, q.arabic, q.lesson, q.level, q.practice, q.number), issue = reason)
        }
        if (!q.share) return@withContext local()
        if (!q.online) return@withContext local(TutorIssue.OFFLINE)
        if (!q.owner.signedIn || sessions.getSessionToken() == null) return@withContext local(TutorIssue.SIGN_IN)
        val body = NetworkAiGenerateRequest(
            prompt = q.prompt, isArabic = q.arabic, level = q.level.name,
            lessonId = q.lesson?.id, history = q.history.takeLast(3), imageJpeg = q.jpeg, shareWithTutor = true
        )
        try {
            val response = withTimeoutOrNull(26_000L) {
                app.apiService.generateAiGuidance(body, tag(q.owner))
            } ?: return@withContext local(TutorIssue.OFFLINE)
            check(current(q.owner))
            val answer = response.body()
            if (response.isSuccessful && answer != null && answer.isServerProcessed &&
                answer.model.isNotBlank() && answer.text.isNotBlank() && answer.text.length <= 6500) {
                TutorResult(StudyReply(answer.text.trim()), cloud = true)
            } else {
                val reason = issue(response.code())
                // Do not reinterpret a content moderation refusal as a loss of connectivity.
                if (reason == TutorIssue.BLOCKED || reason == TutorIssue.INVALID) TutorResult(null, issue = reason)
                else local(reason)
            }
        } catch (e: CancellationException) { throw e }
          catch (_: java.io.IOException) { local(TutorIssue.OFFLINE) }
          catch (_: Exception) { local(TutorIssue.UNAVAILABLE) }
    }

    private fun issue(status: Int) = when (status) {
        401 -> TutorIssue.SIGN_IN
        400, 413, 415 -> TutorIssue.INVALID
        422 -> TutorIssue.BLOCKED
        429 -> TutorIssue.LIMIT
        else -> TutorIssue.UNAVAILABLE
    }

    // One explicitly saved, bounded transcript. Logout, session and tenant changes erase the slot.
    override suspend fun restore(owner: TutorOwner, lessonId: String?) = withContext(Dispatchers.IO) {
        synchronized(sessions) {
            if (!owner.signedIn || !current(owner)) return@synchronized null
            val saved = encrypted.getEncryptedString(key)?.let { JSONObject(it) } ?: return@synchronized null
            if (saved.getString("uid") != owner.user || saved.getString("sid") != owner.session ||
                saved.getString("org") != owner.org.orEmpty() || saved.getString("lesson") != lessonId.orEmpty()
            ) return@synchronized null
            val pairs = saved.getJSONArray("turns")
            List(pairs.length().coerceAtMost(12)) { i ->
                val pair = pairs.getJSONObject(i)
                TutorTurn(pair.getString("question"), pair.getString("answer"), pair.getBoolean("cloud"))
            }
        }
    }

    override suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?) = withContext(Dispatchers.IO) {
        synchronized(sessions) {
            if (!owner.signedIn || !current(owner)) return@synchronized
            val json = turns?.let {
                val pairs = JSONArray()
                it.filterNot { pair -> pair.image }.takeLast(12).forEach { pair ->
                    pairs.put(JSONObject().put("question", pair.question).put("answer", pair.answer).put("cloud", pair.cloud))
                }
                JSONObject().put("uid", owner.user).put("sid", owner.session).put("org", owner.org.orEmpty())
                    .put("lesson", lessonId.orEmpty()).put("turns", pairs).toString()
            }
            encrypted.replaceEncrypted(mapOf(key to json))
        }
    }
}
