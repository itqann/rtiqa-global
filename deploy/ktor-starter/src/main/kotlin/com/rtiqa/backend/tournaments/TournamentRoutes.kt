package com.rtiqa.backend.tournaments

import com.rtiqa.backend.auth.isUUID
import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receiveNullable
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.util.UUID

private val logger = LoggerFactory.getLogger("TournamentRoutes")

fun Route.tournamentRoutes(
    tournamentRepository: TournamentRepository = TournamentRepository(),
    authProvider: String = "auth-jwt",
    transactionRunner: (suspend (suspend (Connection) -> Any?) -> Any?)? = null
) {
    val runTransaction: suspend (suspend (Connection) -> Any?) -> Any? =
        transactionRunner ?: { block -> DatabaseFactory.transaction(block) }

    authenticate(authProvider) {
        route("/api/v1/tournaments") {

            // GET /api/v1/tournaments - List tournaments
            get {
                val userId = extractTournamentUserId(call)
                val scope = call.request.queryParameters["scope"]
                val category = call.request.queryParameters["category"]
                val status = call.request.queryParameters["status"]

                try {
                    @Suppress("UNCHECKED_CAST")
                    val list = runTransaction { conn ->
                        tournamentRepository.getTournaments(conn, userId, scope, category, status)
                    } as? List<TournamentDto> ?: emptyList()

                    call.respond(HttpStatusCode.OK, list)
                } catch (e: Exception) {
                    logger.error("Failed to list tournaments", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Failed to fetch tournaments"))
                }
            }

            // GET /api/v1/tournaments/{tournamentId} - Tournament Details
            get("/{tournamentId}") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@get
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)

                try {
                    val tournament = runTransaction { conn ->
                        tournamentRepository.getTournamentById(conn, tournamentId, userId)
                    } as? TournamentDto

                    if (tournament != null) {
                        call.respond(HttpStatusCode.OK, tournament)
                    } else {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Tournament not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch tournament $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // GET /api/v1/tournaments/{tournamentId}/questions - Questions (without answers)
            get("/{tournamentId}/questions") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@get
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)
                if (userId == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
                    return@get
                }

                try {
                    @Suppress("UNCHECKED_CAST")
                    val questions = runTransaction { conn ->
                        tournamentRepository.getTournamentQuestionsForParticipant(conn, tournamentId, userId)
                    } as? List<TournamentQuestionDto>
                    if (questions == null) {
                        call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Active registered participant required"))
                    } else {
                        call.respond(HttpStatusCode.OK, questions)
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch questions for tournament $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/register - Register participant
            post("/{tournamentId}/register") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@post
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)

                if (userId == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "User authentication required"))
                    return@post
                }

                try {
                    val result = runTransaction { conn ->
                        tournamentRepository.registerUser(conn, tournamentId, userId)
                    } as? TournamentRegisterResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Registration failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed registration for tournament $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/submit - Authoritative Anti-Cheat Submission
            post("/{tournamentId}/submit") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@post
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)

                if (userId == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "User authentication required"))
                    return@post
                }

                val request = try {
                    call.receiveNullable<TournamentSubmitRequestDto>()
                } catch (e: Exception) {
                    null
                } ?: TournamentSubmitRequestDto()

                try {
                    val response = runTransaction { conn ->
                        tournamentRepository.submitTournamentAnswers(conn, tournamentId, userId, request)
                    } as? TournamentSubmitResponseDto

                    if (response != null) {
                        call.respond(HttpStatusCode.OK, response)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Submission processing failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed submission for tournament $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // GET /api/v1/tournaments/{tournamentId}/leaderboard - Safe Leaderboard with child protection
            get("/{tournamentId}/leaderboard") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@get
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)

                try {
                    val leaderboard = runTransaction { conn ->
                        tournamentRepository.getLeaderboard(conn, tournamentId, userId)
                    } as? TournamentLeaderboardDto

                    if (leaderboard != null) {
                        call.respond(HttpStatusCode.OK, leaderboard)
                    } else {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Leaderboard not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch leaderboard for $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // GET /api/v1/tournaments/{tournamentId}/certificate - Verified Digital Certificate
            get("/{tournamentId}/certificate") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@get
                }
                val tournamentId = UUID.fromString(tIdParam)
                val userId = extractTournamentUserId(call)

                if (userId == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "User authentication required"))
                    return@get
                }

                try {
                    val certificate = runTransaction { conn ->
                        tournamentRepository.getCertificate(conn, tournamentId, userId)
                    } as? TournamentCertificateDto

                    if (certificate != null) {
                        call.respond(HttpStatusCode.OK, certificate)
                    } else {
                        call.respond(
                            HttpStatusCode.NotFound,
                            mapOf("error" to "No completed tournament participation certificate found for this user.")
                        )
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch certificate for $tIdParam", e)
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }
        }
    }
}

private fun extractTournamentUserId(call: ApplicationCall): UUID? {
    val subject = call.principal<JWTPrincipal>()?.payload?.subject
    return if (isUUID(subject)) UUID.fromString(subject) else null
}
