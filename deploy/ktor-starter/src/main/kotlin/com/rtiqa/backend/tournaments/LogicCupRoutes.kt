package com.rtiqa.backend.tournaments

import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.core.readBytes
import io.ktor.utils.io.readRemaining
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.sql.SQLException
import java.util.UUID

private val logger = LoggerFactory.getLogger("LogicCupRoutes")

internal fun Route.logicCupRoutes(
    transaction: suspend (UUID?, (Connection) -> JsonObject) -> JsonObject =
        { user, block -> DatabaseFactory.scoped(user) { block(it) } }
) {
    val tournaments = TournamentRepository()

    suspend fun ApplicationCall.run(requireActor: Boolean = false, block: (Connection) -> JsonObject) {
        response.header(HttpHeaders.CacheControl, "no-store")
        val user = principal<JWTPrincipal>()?.payload?.subject?.let(UUID::fromString)
        if (requireActor && user == null) {
            respond(HttpStatusCode.Unauthorized, mapOf("status" to "SIGN_IN"))
            return
        }
        val result = try {
            transaction(user, block)
        } catch (e: SQLException) {
            logger.warn("Logic Cup database request failed with SQLSTATE {}", e.sqlState)
            respond(HttpStatusCode.ServiceUnavailable, mapOf("status" to "TRY_AGAIN"))
            return
        }
        respond(result)
    }

    route("/api/v1/logic-cup") {
        authenticate("auth-jwt", optional = true) {
            get {
                call.run { connection ->
                    val state = connection.createStatement().use { statement ->
                        statement.executeQuery("SELECT mobile.logic_cup_state()").use { rows ->
                            check(rows.next())
                            Json.parseToJsonElement(rows.getString(1)).jsonObject
                        }
                    }
                    if (state["participantStatus"]?.jsonPrimitive?.content == "IN_PROGRESS" &&
                        state["eligibility"]?.jsonPrimitive?.content == "OK") {
                        val id = UUID.fromString(checkNotNull(state["id"]).jsonPrimitive.content)
                        JsonObject(state + ("questions" to Json.encodeToJsonElement(
                            tournaments.getTournamentQuestions(connection, id, logicCup = true)
                        )))
                    } else {
                        state
                    }
                }
            }
        }
        authenticate("auth-jwt") {
            post("/register") {
                call.run(requireActor = true) { connection -> cupAction(connection, "register") }
            }
            post("/start") {
                call.run(requireActor = true) { connection -> cupAction(connection, "start") }
            }
            post("/submit") {
                val bytes = call.receiveChannel().readRemaining(8193L).readBytes()
                if (bytes.size > 8192) {
                    call.respond(HttpStatusCode.PayloadTooLarge)
                    return@post
                }
                val answers = try {
                    Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                } catch (_: IllegalArgumentException) {
                    call.respond(HttpStatusCode.BadRequest)
                    return@post
                }
                call.run(requireActor = true) { connection -> cupAction(connection, "submit", answers) }
            }
        }
    }
}

private fun cupAction(connection: Connection, action: String, answers: JsonObject? = null): JsonObject =
    connection.prepareStatement("SELECT mobile.logic_cup_entry(?, ?::jsonb)").use { statement ->
        statement.setString(1, action)
        statement.setString(2, answers?.toString())
        statement.executeQuery().use { rows ->
            check(rows.next())
            JsonObject(mapOf("status" to JsonPrimitive(rows.getString(1))))
        }
    }
