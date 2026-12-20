package com.rtiqa.mobile.data.repository

import com.rtiqa.mobile.data.tutor.PhoneTutorModel
import com.rtiqa.mobile.data.tutor.TutorModel
import com.rtiqa.core.ai.Practice
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.ai.StudyPath
import com.rtiqa.core.ai.StudyProgress
import com.rtiqa.core.ai.StudyReply
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.network.api.NetworkAiGenerateRequest
import com.rtiqa.core.network.api.NetworkAiGenerateResponse
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.api.TutorSession
import com.rtiqa.core.network.session.RestSessionStoreImpl
import com.rtiqa.core.security.SecurityManager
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

enum class TutorIssue { SIGN_IN, UNAVAILABLE, OFFLINE, LIMIT, BLOCKED, INVALID, SAVE, SPEECH, MODEL, SUBJECT }

data class TutorTurn(val question: String, val answer: String, val cloud: Boolean, val generated: Boolean = false) {
    override fun toString() = "TutorTurn(redacted)"
}
data class TutorResult(val reply: StudyReply?, val cloud: Boolean = false, val issue: TutorIssue? = null, val generated: Boolean = false)

/** Only the lesson identifier and presentation options can cross this boundary. */
data class ExerciseRequest(val owner: TutorOwner, val arabic: Boolean, val level: StudyLevel, val lessonId: String?) {
    override fun toString() = "ExerciseRequest(redacted)"
}

interface TutorRepository {
    val model: TutorModel? get() = null
    fun current(owner: TutorOwner): Boolean
    suspend fun exercise(request: ExerciseRequest): TutorResult
    fun progress(owner: TutorOwner, ar: Boolean, path: StudyPath, write: StudyProgress? = null): StudyProgress
    suspend fun restore(owner: TutorOwner, lessonId: String?): List<TutorTurn>?
    suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?)
}

/** Never dispatch a local question, restored transcript or guest message to a provider. */
class AiRepository internal constructor(
    private val sessions: RestSessionStoreImpl,
    private val encrypted: SecurityManager,
    private val api: () -> RtiqaApiService,
    modelFactory: () -> TutorModel? = { null }
) : TutorRepository {
    constructor(app: AppDiContainer) : this(
        app.restSessionStore, app.coreDiContainer.securityManager, { app.apiService },
        { PhoneTutorModel(app.context) }
    )

    override val model: TutorModel? by lazy(modelFactory)
    private val key = RestSessionStoreImpl.TUTOR_HISTORY_KEY

    override fun current(owner: TutorOwner): Boolean = synchronized(sessions) {
        owner.session == sessions.getSessionId() && owner.org == sessions.getActiveOrganizationId() &&
            (if (owner.signedIn) sessions.matchesOwner() && owner.user == encrypted.getEncryptedString("user_id")
            else owner.session == null && owner.user == null)
    }

    override suspend fun exercise(request: ExerciseRequest): TutorResult = fetchTutorExercise(
        request, api, { current(request.owner) }, { sessions.getSessionToken() != null }
    )

    // Save only counters. A guest has a shared device slot, separate from the encrypted session slot.
    override fun progress(owner: TutorOwner, ar: Boolean, path: StudyPath, write: StudyProgress?): StudyProgress =
        synchronized(sessions) {
            check(current(owner))
            val slot = if (owner.signedIn) RestSessionStoreImpl.TUTOR_PROGRESS_KEY else "rtiqa_tutor_guest_progress_v1"
            val key = (if (ar) "ar." else "en.") + path.name
            val fields = encrypted.getEncryptedString(slot)?.let { JSONObject(it) } ?: JSONObject()
            if (write != null) {
                fields.put(key, write.completed).put("$key.mastery", write.mastery)
                encrypted.putEncryptedString(slot, fields.toString())
                write
            } else StudyProgress(fields.optInt(key, 0).coerceIn(0, 999999), fields.optInt("$key.mastery", 0).coerceIn(0, 6))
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
                TutorTurn(pair.getString("question"), pair.getString("answer"), pair.getBoolean("cloud"), pair.optBoolean("generated", false))
            }
        }
    }

    override suspend fun save(owner: TutorOwner, lessonId: String?, turns: List<TutorTurn>?) = withContext(Dispatchers.IO) {
        synchronized(sessions) {
            if (!owner.signedIn || !current(owner)) return@synchronized
            val json = turns?.let {
                val pairs = JSONArray()
                it.takeLast(12).forEach { pair ->
                    pairs.put(JSONObject().put("question", pair.question).put("answer", pair.answer).put("cloud", pair.cloud).put("generated", pair.generated))
                }
                JSONObject().put("uid", owner.user).put("sid", owner.session).put("org", owner.org.orEmpty())
                    .put("lesson", lessonId.orEmpty()).put("turns", pairs).toString()
            }
            encrypted.replaceEncrypted(mapOf(key to json))
        }
    }
}

/** Shared production transport boundary; tests exercise the same request and response validation. */
internal suspend fun fetchTutorExercise(
    request: ExerciseRequest,
    api: () -> RtiqaApiService,
    current: () -> Boolean,
    hasSessionToken: () -> Boolean
): TutorResult = withContext(Dispatchers.IO) {
    val owner = request.owner
    check(current())
    fun failed(reason: TutorIssue) = TutorResult(null, issue = reason)
    try {
        withTimeoutOrNull(8500L) {
            val lessonId = request.lessonId
            val answer: NetworkAiGenerateResponse?
            val expectedModel: String
            if (lessonId == null) {
                // A fixed anonymous request returns every level in both languages.
                val packet = api().dailyTutor()
                if (!packet.isSuccessful) return@withTimeoutOrNull failed(issue(packet.code()))
                val locale = if (request.arabic) "ar" else "en"
                answer = packet.body()?.get("${locale}_${request.level.name}")
                expectedModel = "rtiqa-daily-v1"
            } else {
                if (!owner.signedIn || owner.org == null || !hasSessionToken()) {
                    return@withTimeoutOrNull failed(TutorIssue.SIGN_IN)
                }
                val checkAccess = api().tutorAvailability(TutorSession(checkNotNull(owner.session), owner.org))
                if (!checkAccess.isSuccessful) return@withTimeoutOrNull failed(issue(checkAccess.code()))
                val access = checkAccess.body()
                // An older server backed by a general provider cannot authorize this request.
                if (access?.available != true || !access.schoolReview || !current()) {
                    return@withTimeoutOrNull failed(TutorIssue.UNAVAILABLE)
                }
                val query = NetworkAiGenerateRequest(
                    prompt = "LESSON_REVIEW_V1", isArabic = request.arabic, level = request.level.name,
                    lessonId = lessonId, shareWithTutor = true
                )
                val response = api().generateAiGuidance(query, TutorSession(checkNotNull(owner.session), owner.org))
                if (!response.isSuccessful) return@withTimeoutOrNull failed(issue(response.code()))
                answer = response.body()
                expectedModel = "rtiqa-lesson-v1"
            }
            check(current())
            val expected = answer?.expected
            val hint = answer?.hint
            if (answer == null || !answer.isServerProcessed || answer.model != expectedModel ||
                answer.text.isBlank() || answer.text.length > 1000 || expected.isNullOrBlank() ||
                expected.length > 32 || expected.any { it.isWhitespace() } || hint.isNullOrBlank() || hint.length > 350
            ) return@withTimeoutOrNull failed(TutorIssue.UNAVAILABLE)
            TutorResult(StudyReply(answer.text, Practice(expected, hint)), cloud = true)
        } ?: failed(TutorIssue.OFFLINE)
    } catch (e: CancellationException) { throw e }
      catch (_: java.io.IOException) { failed(TutorIssue.OFFLINE) }
      catch (_: Exception) { failed(TutorIssue.UNAVAILABLE) }
}

private fun issue(status: Int) = when (status) {
    401 -> TutorIssue.SIGN_IN
    400, 413, 415 -> TutorIssue.INVALID
    422 -> TutorIssue.BLOCKED
    429 -> TutorIssue.LIMIT
    else -> TutorIssue.UNAVAILABLE
}
