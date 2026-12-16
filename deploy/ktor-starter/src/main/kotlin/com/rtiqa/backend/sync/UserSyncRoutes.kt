package com.rtiqa.backend.sync

import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import java.util.UUID

fun Route.userSyncRoutes(repository: UserSyncRepository = UserSyncRepository()) {
    authenticate("auth-jwt") {
        get("/api/v1/user/profile") {
            val id = call.principal<JWTPrincipal>()?.payload?.subject
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@get call.respond(HttpStatusCode.Unauthorized)
            val profile = DatabaseFactory.scoped(id) { repository.getUserProfile(it, id) }
            if (profile == null) call.respond(HttpStatusCode.NotFound) else call.respond(profile)
        }
        post("/api/v1/user/requests/{action}") {
            val action = call.parameters["action"]
            if (action !in setOf("EXPORT", "ERASURE", "REVOKE_CONSENT")) {
                return@post call.respond(HttpStatusCode.BadRequest)
            }
            val subject = call.principal<JWTPrincipal>()?.payload?.subject
                ?: return@post call.respond(HttpStatusCode.Unauthorized)
            DatabaseFactory.scoped(UUID.fromString(subject)) { conn ->
                conn.prepareStatement(
                    """INSERT INTO privacy_requests(subject_id,action) VALUES(actor(),?)
                       ON CONFLICT(subject_id,action) WHERE resolved_at IS NULL DO NOTHING"""
                ).use { stmt -> stmt.setString(1, action); stmt.executeUpdate() }
            }
            call.respond(HttpStatusCode.Accepted)
        }
        // No production grants for client-authored rewards, consent, AI spend or account administration.
        post("/api/v1/sync") { call.respond(HttpStatusCode.Forbidden) }
        post("/api/v1/ai/generate") { call.respond(HttpStatusCode.Forbidden) }
        put("/api/v1/user/child-safety") { call.respond(HttpStatusCode.Forbidden) }
        get("/api/v1/user/export") { call.respond(HttpStatusCode.Forbidden) }
        delete("/api/v1/user/account") { call.respond(HttpStatusCode.Forbidden) }
    }
}
