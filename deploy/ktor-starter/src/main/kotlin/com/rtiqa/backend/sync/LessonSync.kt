package com.rtiqa.backend.sync

import com.rtiqa.backend.auth.*
import com.rtiqa.backend.courses.CompleteLessonResult
import com.rtiqa.backend.courses.CourseRepository
import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.utils.io.core.readBytes
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
internal data class LessonUpdate(
    val orgId: String, val courseId: String, val lessonId: String, val progress: Double
)

internal fun SyncPayloadDto.validatedLessons(user: UUID, org: UUID): List<LessonUpdate> {
    require(userId == user.toString() && progressUpdates.size in 1..25)
    val seen = mutableSetOf<String>()
    return progressUpdates.map { event ->
        require(event.keys == setOf("type","payload","id") && event["type"] == "LESSON_PROGRESS_UPDATE")
        require(isUUID(event["id"]) && seen.add(event.getValue("id")))
        val raw = event.getValue("payload")
        require(raw.length <= 512)
        Json.decodeFromString<LessonUpdate>(raw).also {
            require(it.orgId == org.toString() && isUUID(it.lessonId) && isUUID(it.courseId))
            require(it.progress in 0.0..1.0)
        }
    }.sortedBy { it.courseId }
}

private class RejectedLesson : RuntimeException()

internal suspend fun ApplicationCall.syncLessons() {
    val actor = principal<JWTPrincipal>()?.payload?.subject
    val tenant = request.header("X-Tenant-ID")
    if (!isUUID(actor) || !isUUID(tenant)) return respond(HttpStatusCode.Forbidden)
    val user = UUID.fromString(actor)
    val org = UUID.fromString(tenant)
    if ((request.contentLength() ?: 0L) > 32768L) return respond(HttpStatusCode.PayloadTooLarge)
    if (!request.contentType().match(ContentType.Application.Json)) return respond(HttpStatusCode.UnsupportedMediaType)
    val lessons = try {
        // Cap chunked requests too. The generic API decoder tolerates unknown properties.
        val bytes = receiveChannel().readRemaining(32769L).readBytes()
        if (bytes.size > 32768) return respond(HttpStatusCode.PayloadTooLarge)
        Json.decodeFromString<SyncPayloadDto>(bytes.decodeToString(throwOnInvalidSequence = true))
            .validatedLessons(user, org)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        return respond(HttpStatusCode.BadRequest)
    }
    if (DatabaseFactory.role(user, org) != "STUDENT") return respond(HttpStatusCode.Forbidden)
    val repository = CourseRepository()
    try {
        DatabaseFactory.transactionWithTenant(TenantContext(user, org, EnterpriseRole.STUDENT)) { conn ->
            for (lesson in lessons) {
                val result = repository.completeLesson(conn, UUID.fromString(lesson.courseId),
                    UUID.fromString(lesson.lessonId), org, user, fraction = lesson.progress)
                if (result !is CompleteLessonResult.Success) throw RejectedLesson()
            }
        }
    } catch (_: RejectedLesson) {
        return respond(HttpStatusCode.Forbidden)
    }
    respond(SyncResponseDto(true, System.currentTimeMillis(), "LESSON_PROGRESS_ACCEPTED"))
}
