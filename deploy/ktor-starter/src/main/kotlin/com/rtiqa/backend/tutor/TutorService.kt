package com.rtiqa.backend.tutor

import com.rtiqa.backend.auth.isUUID
import com.rtiqa.backend.database.DatabaseFactory
import com.rtiqa.backend.sync.AiGenerateRequest
import com.rtiqa.backend.sync.AiGenerateResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import io.ktor.utils.io.core.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.sql.SQLException
import java.util.UUID

internal data class TutorOwner(val user: UUID, val tenant: UUID?, val session: UUID)
internal data class TutorLesson(val title: String, val text: String, val level: String, val audience: String)

internal class TutorFailure(val status: HttpStatusCode) : Exception()
internal fun reject(status: HttpStatusCode): Nothing = throw TutorFailure(status)

internal interface TutorAccess {
    suspend fun available(owner: TutorOwner): Boolean
    suspend fun reserve(owner: TutorOwner, question: AiGenerateRequest): TutorLesson?
}

internal object PostgresTutorAccess : TutorAccess {
    private fun allowed(conn: Connection, owner: TutorOwner) =
        conn.prepareStatement("SELECT mobile.live_session(?) AND rtiqa_tutor.allowed()").use {
            it.setObject(1, owner.session)
            it.executeQuery().use { rows -> rows.next() && rows.getBoolean(1) }
        }

    override suspend fun available(owner: TutorOwner) =
        DatabaseFactory.scoped(owner.user, owner.tenant) { allowed(it, owner) }

    // Read through the invoker views, with the same RLS and locale as the lesson viewer.
    internal fun source(conn: Connection, lesson: UUID): TutorLesson? =
        conn.prepareStatement("""
            SELECT l.title, left(l.content, 3200), c.level, c.target_age_group
            FROM mobile.localized_lessons l JOIN mobile.localized_courses c ON c.id=l.course_id
            JOIN mobile.lessons original ON original.id=l.id
            JOIN mobile.courses parent ON parent.id=c.id
            WHERE (mobile.clearance()='ADULT' OR
                   (mobile.clearance()='GUARDIAN' AND original.child_reviewed_at<=now() AND parent.child_reviewed_at<=now()))
              AND l.id=? AND c.organization_id=mobile.tenant() AND c.content_status='PUBLISHED'
              AND nullif(btrim(l.content),'') IS NOT NULL
        """.trimIndent()).use { query ->
            query.setObject(1, lesson)
            query.executeQuery().use { r ->
                if (!r.next()) null else TutorLesson(r.getString(1), r.getString(2),
                    r.getString(3).orEmpty(), r.getString(4).orEmpty())
            }
        }

    override suspend fun reserve(owner: TutorOwner, question: AiGenerateRequest): TutorLesson? =
        DatabaseFactory.scoped(owner.user, owner.tenant, if (question.isArabic) "ar" else "en") { conn ->
            if (!allowed(conn, owner)) reject(HttpStatusCode.Forbidden)
            val lesson = question.lessonId?.let {
                if (owner.tenant == null) reject(HttpStatusCode.Forbidden)
                source(conn, UUID.fromString(it)) ?: reject(HttpStatusCode.Forbidden)
            }
            if (lesson != null && privateText(lesson.title + "\n" + lesson.text)) {
                reject(HttpStatusCode.UnprocessableEntity)
            }
            val ok = conn.createStatement().use { s ->
                s.executeQuery("SELECT rtiqa_tutor.reserve()").use { it.next() && it.getBoolean(1) }
            }
            if (!ok) reject(HttpStatusCode.TooManyRequests)
            lesson
        }
}

private val contact = Regex("""(?i)([\w.+-]+@[\w.-]+\.\w+|(?:\+?\p{Nd}[- ()]?){9,}|bearer\s+\S+|https?://|www\.)""")
internal fun privateText(value: String) = contact.containsMatchIn(value)
internal fun validateQuestion(q: AiGenerateRequest) {
    if (!q.shareWithTutor) reject(HttpStatusCode.Forbidden)
    if (q.prompt.isBlank() || q.prompt.length > 1000 || q.history.size > 3 ||
        q.level !in setOf("PRIMARY", "STANDARD", "ADVANCED") ||
        (q.lessonId != null && !isUUID(q.lessonId)) ||
        q.history.any { it.question.isBlank() || it.question.length > 500 || it.answer.isBlank() || it.answer.length > 900 }
    ) reject(HttpStatusCode.BadRequest)
    if (privateText(q.prompt) || q.history.any { privateText(it.question) || privateText(it.answer) }) {
        reject(HttpStatusCode.UnprocessableEntity)
    }
}

internal fun interface TutorProvider {
    fun validate(question: AiGenerateRequest) = Unit
    suspend fun generate(question: AiGenerateRequest, lesson: TutorLesson?): AiGenerateResponse
}

class TutorService internal constructor(
    internal val provider: TutorProvider,
    internal val access: TutorAccess
)

private const val MAX_BODY = 400_000L
private suspend fun ApplicationCall.tutorRequest(limit: Long): AiGenerateRequest {
    if (!request.contentType().match(ContentType.Application.Json)) reject(HttpStatusCode.UnsupportedMediaType)
    if ((request.header(HttpHeaders.ContentLength)?.toLongOrNull() ?: 0L) > limit) reject(HttpStatusCode(413, "Payload Too Large"))
    val bytes = receiveChannel().readRemaining(limit + 1).readBytes()
    if (bytes.size > limit) reject(HttpStatusCode(413, "Payload Too Large"))
    val q = try {
        Json.decodeFromString<AiGenerateRequest>(bytes.decodeToString(throwOnInvalidSequence = true))
    } catch (_: IllegalArgumentException) { reject(HttpStatusCode.BadRequest) }
      catch (_: java.nio.charset.CharacterCodingException) { reject(HttpStatusCode.BadRequest) }
    validateQuestion(q)
    return q
}

private suspend fun ApplicationCall.runTutor(service: TutorService?, generate: Boolean) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    if (service == null) return respond(HttpStatusCode.Forbidden)
    val payload = principal<JWTPrincipal>()?.payload ?: return respond(HttpStatusCode.Unauthorized)
    val uid = payload.subject
    val sid = payload.getClaim("session_id").asString()
    val tenant = request.header("X-Tenant-Id")
    if (!isUUID(uid) || !isUUID(sid)) return respond(HttpStatusCode.Unauthorized)
    if (tenant != null && !isUUID(tenant)) return respond(HttpStatusCode.BadRequest)
    val owner = TutorOwner(UUID.fromString(uid), tenant?.let(UUID::fromString), UUID.fromString(sid))
    try {
        if (!service.access.available(owner)) reject(HttpStatusCode.Forbidden)
        if (!generate) return respond(mapOf("available" to true,
            "schoolReview" to (service.provider === SchoolTutor)))
        val request = tutorRequest(if (service.provider === SchoolTutor) 2048L else MAX_BODY)
        service.provider.validate(request)
        val question = if (request.imageJpeg == null) request else withContext(Dispatchers.Default) {
            request.copy(imageJpeg = sanitizedImage(request.imageJpeg))
        }
        val lesson = service.access.reserve(owner, question)
        val answer = withTimeoutOrNull(20_000L) { service.provider.generate(question, lesson) }
            ?: reject(HttpStatusCode.ServiceUnavailable)
        if (!service.access.available(owner)) reject(HttpStatusCode.Forbidden)
        respond(answer)
    } catch (e: CancellationException) {
        throw e
    } catch (e: TutorFailure) {
        respond(e.status)
    } catch (e: SQLException) {
        respond(if (e.sqlState in setOf("40001", "55P03")) HttpStatusCode.TooManyRequests
            else HttpStatusCode.ServiceUnavailable)
    } catch (_: Exception) {
        // No payload, access token, SQL diagnostic or upstream error in logs or responses.
        respond(HttpStatusCode.ServiceUnavailable)
    }
}

/** Called inside the existing auth-jwt route only. */
internal fun Route.tutorRoutes(service: TutorService?) {
    get("/api/v1/ai/availability") { call.runTutor(service, false) }
    post("/api/v1/ai/generate") { call.runTutor(service, true) }
}
