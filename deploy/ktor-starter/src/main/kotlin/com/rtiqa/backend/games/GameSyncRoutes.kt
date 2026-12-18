package com.rtiqa.backend.games

import com.rtiqa.backend.auth.isUUID
import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.core.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.util.UUID

private val logger = LoggerFactory.getLogger("GameSyncRoutes")
private val lenientDecoder = Json { ignoreUnknownKeys = true; isLenient = false }

interface GameSyncHandler {
    suspend fun syncRounds(userId: UUID, rounds: List<GameSessionSyncItemDto>): GameSyncBatchResponseDto?
    suspend fun getHistory(userId: UUID, limit: Int): GameHistoryResponseDto?
}

class DatabaseGameSyncHandler(
    private val repository: GameSyncRepository = GameSyncRepository()
) : GameSyncHandler {
    override suspend fun syncRounds(
        userId: UUID,
        rounds: List<GameSessionSyncItemDto>
    ): GameSyncBatchResponseDto = DatabaseFactory.scoped(userId) { conn ->
        repository.syncRounds(conn, userId, rounds)
    }

    override suspend fun getHistory(userId: UUID, limit: Int): GameHistoryResponseDto? =
        DatabaseFactory.scoped(userId) { conn ->
            repository.getGameHistory(conn, userId, limit)
        }
}

fun Route.gameSyncRoutes(
    handler: GameSyncHandler = DatabaseGameSyncHandler(),
    authProvider: String = "auth-jwt",
    available: Boolean = com.rtiqa.backend.database.ReleaseSchema.gameSync,
    supportedGameTypes: Set<String> = GameScoringPolicy.VALID_GAME_TYPES
) {
    authenticate(authProvider) {
        route("/api/v1/games") {
            // Keep authentication and the offline queue intact when server scoring is unavailable.
            if (!available) {
                post("/records/sync") { call.respond(HttpStatusCode.ServiceUnavailable) }
                get("/records") { call.respond(HttpStatusCode.ServiceUnavailable) }
                return@route
            }
            post("/records/sync") {
                val subject = call.principal<JWTPrincipal>()?.payload?.subject
                if (!isUUID(subject)) {
                    return@post call.respond(HttpStatusCode.Unauthorized)
                }
                val userId = UUID.fromString(subject)

                if ((call.request.contentLength() ?: 0L) > 32768L) {
                    return@post call.respond(HttpStatusCode.PayloadTooLarge)
                }
                if (!call.request.contentType().match(ContentType.Application.Json)) {
                    return@post call.respond(HttpStatusCode.UnsupportedMediaType)
                }

                val validatedRounds = try {
                    val bytes = call.receiveChannel().readRemaining(32769L).readBytes()
                    if (bytes.size > 32768) {
                        return@post call.respond(HttpStatusCode.PayloadTooLarge)
                    }
                    val request = lenientDecoder.decodeFromString<GameSyncBatchRequestDto>(
                        bytes.decodeToString(throwOnInvalidSequence = true)
                    )
                    GameScoringPolicy.validateBatch(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        mapOf("error" to (e.message ?: "Invalid game sync payload"))
                    )
                }

                if (validatedRounds.any { it.gameType !in supportedGameTypes }) {
                    return@post call.respond(HttpStatusCode.ServiceUnavailable,
                        mapOf("error" to "Game type is not enabled for this release"))
                }
                try {
                    val response = handler.syncRounds(userId, validatedRounds)
                    if (response == null) {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "User profile not found"))
                    } else {
                        call.respond(HttpStatusCode.OK, response)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: java.sql.SQLException) {
                    when (e.sqlState) {
                        "42501" -> call.respond(HttpStatusCode.Unauthorized)
                        "23503" -> call.respond(HttpStatusCode.NotFound, mapOf("error" to "User profile not found"))
                        "22023", "23514" -> call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid game session metrics"))
                        else -> {
                            logger.error("SQL failure syncing game rounds: ${e.sqlState}")
                            call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Failed to sync game rounds"))
                        }
                    }
                } catch (e: Exception) {
                    logger.error("Failed syncing game rounds: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Failed to sync game rounds"))
                }
            }

            get("/records") {
                val subject = call.principal<JWTPrincipal>()?.payload?.subject
                if (!isUUID(subject)) {
                    return@get call.respond(HttpStatusCode.Unauthorized)
                }
                val userId = UUID.fromString(subject)
                val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 100) ?: 50

                try {
                    val history = handler.getHistory(userId, limit)
                    if (history == null) {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "User profile not found"))
                    } else {
                        call.respond(HttpStatusCode.OK, history)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("Failed fetching game history: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Failed to fetch game history"))
                }
            }
        }
    }
}
