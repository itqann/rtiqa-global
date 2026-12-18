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
import io.ktor.server.request.header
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
    catalogOnly: Boolean = true,
    transactionRunner: (suspend (suspend (Connection) -> Any?) -> Any?)? = null
) {
    suspend fun runTransaction(call: ApplicationCall, block: suspend (Connection) -> Any?): Any? =
        if (transactionRunner != null) transactionRunner(block) else DatabaseFactory.scoped(
            extractTournamentUserId(call),
            locale = com.rtiqa.backend.auth.requestLocale(call.request.header("Accept-Language")), block = block
        )

    authenticate(authProvider, optional = true) {
        route("/api/v1/tournaments") {

            // GET /api/v1/tournaments - List tournaments
            get {
                val userId = extractTournamentUserId(call)
                val scope = call.request.queryParameters["scope"]
                val category = call.request.queryParameters["category"]
                val status = call.request.queryParameters["status"]

                try {
                    @Suppress("UNCHECKED_CAST")
                    val list = runTransaction(call) { conn ->
                        tournamentRepository.getTournaments(conn, userId, scope, category, status)
                    } as? List<TournamentDto> ?: emptyList()

                    call.respond(HttpStatusCode.OK, list)
                } catch (e: Exception) {
                    logger.error("Failed to list tournaments: ${e.javaClass.simpleName}")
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
                    val tournament = runTransaction(call) { conn ->
                        tournamentRepository.getTournamentById(conn, tournamentId, userId)
                    } as? TournamentDto

                    if (tournament != null) {
                        call.respond(HttpStatusCode.OK, tournament)
                    } else {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Tournament not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch tournament: ${e.javaClass.simpleName}")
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

                try {
                    @Suppress("UNCHECKED_CAST")
                    val questions = runTransaction(call) { conn ->
                        tournamentRepository.getTournamentQuestions(conn, tournamentId)
                    } as? List<TournamentQuestionDto> ?: emptyList()

                    call.respond(HttpStatusCode.OK, questions)
                } catch (e: Exception) {
                    logger.error("Failed to fetch questions: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // GET /api/v1/tournaments/{tournamentId}/stages - Multi-stage progression
            get("/{tournamentId}/stages") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@get
                }
                val tournamentId = UUID.fromString(tIdParam)

                try {
                    @Suppress("UNCHECKED_CAST")
                    val stages = runTransaction(call) { conn ->
                        tournamentRepository.getTournamentStages(conn, tournamentId)
                    } as? List<TournamentStageDto> ?: emptyList()

                    call.respond(HttpStatusCode.OK, stages)
                } catch (e: Exception) {
                    logger.error("Failed to fetch stages: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // Never mount competition mutations or public identity records in the mobile service.
            if (catalogOnly) return@route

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
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.registerUser(conn, tournamentId, userId)
                    } as? TournamentRegisterResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Registration failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed registration: ${e.javaClass.simpleName}")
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
                    val response = runTransaction(call) { conn ->
                        tournamentRepository.submitTournamentAnswers(conn, tournamentId, userId, request)
                    } as? TournamentSubmitResponseDto

                    if (response != null) {
                        call.respond(HttpStatusCode.OK, response)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Submission processing failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed submission: ${e.javaClass.simpleName}")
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
                    val leaderboard = runTransaction(call) { conn ->
                        tournamentRepository.getLeaderboard(conn, tournamentId, userId)
                    } as? TournamentLeaderboardDto

                    if (leaderboard != null) {
                        call.respond(HttpStatusCode.OK, leaderboard)
                    } else {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Leaderboard not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch leaderboard: ${e.javaClass.simpleName}")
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
                    val certificate = runTransaction(call) { conn ->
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
                    logger.error("Failed to fetch certificate: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/teams/register - Register team for multi-stage tournament
            post("/{tournamentId}/teams/register") {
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
                    call.receiveNullable<TeamRegistrationRequestDto>()
                } catch (e: Exception) {
                    null
                } ?: TeamRegistrationRequestDto(teamName = "فريق المبدعين")

                try {
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.registerTeam(conn, tournamentId, userId, request)
                    } as? TeamRegistrationResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Team registration failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed team registration: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // GET /api/v1/tournaments/verify-cert/{certificateId} - Public Digital Certificate Verification
            get("/verify-cert/{certificateId}") {
                val certId = call.parameters["certificateId"]
                if (certId.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Certificate ID required"))
                    return@get
                }

                try {
                    val cert = runTransaction(call) { conn ->
                        tournamentRepository.verifyCertificate(conn, certId)
                    } as? CertificateVerificationResponseDto

                    if (cert != null) {
                        call.respond(HttpStatusCode.OK, cert)
                    } else {
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Invalid or unverified certificate ID"))
                    }
                } catch (e: Exception) {
                    logger.error("Verification failed: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/appeals - Submit appeal / objection
            post("/{tournamentId}/appeals") {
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

                val req = try {
                    call.receiveNullable<TournamentAppealRequestDto>()
                } catch (e: Exception) {
                    null
                } ?: TournamentAppealRequestDto(reason = "General score review request")

                try {
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.submitAppeal(conn, tournamentId, userId, req)
                    } as? TournamentAppealResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Appeal submission failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed appeal: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/withdraw - Participant self-withdrawal
            post("/{tournamentId}/withdraw") {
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
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.withdrawParticipant(conn, tournamentId, userId)
                    } as? TournamentActionResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Withdrawal failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed withdrawal: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/advance-stage - Organizer advances tournament to next stage
            post("/{tournamentId}/advance-stage") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@post
                }
                val tournamentId = UUID.fromString(tIdParam)
                val currentStageIndex = call.request.queryParameters["stageIndex"]?.toIntOrNull() ?: 1

                try {
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.advanceTournamentStage(conn, tournamentId, currentStageIndex)
                    } as? TournamentStageAdvanceResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Stage advance failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed stage advance: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }

            // POST /api/v1/tournaments/{tournamentId}/disqualify - Organizer disqualifies participant
            post("/{tournamentId}/disqualify") {
                val tIdParam = call.parameters["tournamentId"]
                if (!isUUID(tIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid tournamentId format"))
                    return@post
                }
                val tournamentId = UUID.fromString(tIdParam)
                val targetUserParam = call.request.queryParameters["targetUserId"]
                if (!isUUID(targetUserParam)) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Valid targetUserId required"))
                    return@post
                }
                val targetUserId = UUID.fromString(targetUserParam)
                val reason = call.request.queryParameters["reason"] ?: "Anti-cheat or policy violation"

                try {
                    val result = runTransaction(call) { conn ->
                        tournamentRepository.disqualifyParticipant(conn, tournamentId, targetUserId, reason)
                    } as? TournamentActionResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Disqualification failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed disqualify: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
                }
            }
        }
    }
}


private fun extractTournamentUserId(call: ApplicationCall): UUID? {
    val jwtSub = call.principal<JWTPrincipal>()?.payload?.subject
    if (jwtSub != null && isUUID(jwtSub)) {
        return UUID.fromString(jwtSub)
    }
    return null
}
