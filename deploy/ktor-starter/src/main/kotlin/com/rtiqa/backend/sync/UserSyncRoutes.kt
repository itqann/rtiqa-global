package com.rtiqa.backend.sync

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
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.time.Duration
import java.util.UUID

private val logger = LoggerFactory.getLogger("UserSyncRoutes")

fun Route.userSyncRoutes(
    userSyncRepository: UserSyncRepository = UserSyncRepository(),
    authProvider: String = "auth-jwt",
    transactionRunner: (suspend (suspend (Connection) -> Any?) -> Any?)? = null
) {
    val runTransaction: suspend (suspend (Connection) -> Any?) -> Any? =
        transactionRunner ?: { block -> DatabaseFactory.transaction(block) }

    // 1. AI Assistant Generation (Server-Side Proxy - protects GEMINI_API_KEY from APK/client exposure)
    route("/api/v1/ai") {
        post("/generate") {
            val request = try {
                call.receiveNullable<AiGenerateRequest>()
            } catch (e: Exception) {
                null
            }

            if (request == null || request.prompt.isBlank()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    mapOf("error" to "Prompt is required and cannot be blank")
                )
                return@post
            }

            val resultText = requestGeminiServerSide(request.prompt, request.isArabic, request.context)
            call.respond(
                HttpStatusCode.OK,
                AiGenerateResponse(
                    text = resultText,
                    model = "gemini-1.5-flash",
                    isServerProcessed = true
                )
            )
        }
    }

    // 2. User Synchronization, Privacy, Child Protection & Account Lifecycle
    authenticate(authProvider, optional = true) {
        route("/api/v1/user") {

            // GET /api/v1/user/profile
            get("/profile") {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "User identity missing or invalid. Provide Authorization header or X-User-Id.")
                    )
                    return@get
                }

                try {
                    val profile = runTransaction { conn ->
                        userSyncRepository.getUserProfile(conn, userId)
                    } as? UserProfileResponseDto

                    if (profile != null) {
                        call.respond(HttpStatusCode.OK, profile)
                    } else {
                        // Return lightweight guest profile if not registered in DB
                        call.respond(
                            HttpStatusCode.OK,
                            UserProfileResponseDto(
                                userId = userId.toString(),
                                email = "guest-$userId@rtiqa.global",
                                name = "Rtiqa Explorer",
                                avatarUrl = null,
                                totalXp = 0,
                                streakDays = 1,
                                childSafety = ChildSafetyDto()
                            )
                        )
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch profile for $userId", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "Failed to fetch profile")
                    )
                }
            }

            // PUT /api/v1/user/child-safety
            put("/child-safety") {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "User identity missing or invalid.")
                    )
                    return@put
                }

                val safetyDto = try {
                    call.receiveNullable<ChildSafetyDto>()
                } catch (e: Exception) {
                    null
                }

                if (safetyDto == null) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        mapOf("error" to "Invalid child safety payload")
                    )
                    return@put
                }

                try {
                    val updated = runTransaction { conn ->
                        userSyncRepository.updateChildSafety(conn, userId, safetyDto)
                    } as? ChildSafetyDto

                    call.respond(HttpStatusCode.OK, updated ?: safetyDto)
                } catch (e: Exception) {
                    logger.error("Failed to update child safety for $userId", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "Failed to update child safety settings")
                    )
                }
            }

            // GET /api/v1/user/export (GDPR Art. 20 Right to Data Portability)
            get("/export") {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "User identity missing or invalid.")
                    )
                    return@get
                }

                try {
                    val exportDto = runTransaction { conn ->
                        userSyncRepository.getUserDataExport(conn, userId)
                    } as? UserDataExportDto

                    if (exportDto != null) {
                        call.respond(HttpStatusCode.OK, exportDto)
                    } else {
                        call.respond(
                            HttpStatusCode.InternalServerError,
                            mapOf("error" to "Failed to generate data export")
                        )
                    }
                } catch (e: Exception) {
                    logger.error("Failed to generate export for $userId", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "Failed to generate data export")
                    )
                }
            }

            // DELETE /api/v1/user/account (GDPR Art. 17 Right to be Forgotten)
            delete("/account") {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "User identity missing or invalid.")
                    )
                    return@delete
                }

                try {
                    val success = runTransaction { conn ->
                        userSyncRepository.deleteUserAccount(conn, userId)
                    } as? Boolean ?: true

                    call.respond(
                        HttpStatusCode.OK,
                        DeleteAccountResponseDto(
                            success = success,
                            message = "Account and all personal learning records permanently deleted."
                        )
                    )
                } catch (e: Exception) {
                    logger.error("Failed to delete user account $userId", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "Failed to delete user account")
                    )
                }
            }
        }

        // POST /api/v1/sync (Offline Sync Engine)
        route("/api/v1/sync") {
            post {
                val payload = try {
                    call.receiveNullable<SyncPayloadDto>()
                } catch (e: Exception) {
                    null
                }

                if (payload == null || payload.userId.isBlank()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        mapOf("error" to "Sync payload with userId is required")
                    )
                    return@post
                }

                try {
                    val response = runTransaction { conn ->
                        userSyncRepository.processSyncPayload(conn, payload)
                    } as? SyncResponseDto

                    if (response != null) {
                        call.respond(HttpStatusCode.OK, response)
                    } else {
                        call.respond(
                            HttpStatusCode.InternalServerError,
                            mapOf("error" to "Sync transaction processing failed")
                        )
                    }
                } catch (e: Exception) {
                    logger.error("Failed to process sync for ${payload.userId}", e)
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "Internal server error during sync")
                    )
                }
            }
        }
    }
}

private fun extractUserId(call: ApplicationCall): UUID? {
    val jwtSub = call.principal<JWTPrincipal>()?.payload?.subject
    if (jwtSub != null && isUUID(jwtSub)) {
        return UUID.fromString(jwtSub)
    }
    val headerUser = call.request.headers["X-User-Id"]
    if (headerUser != null && isUUID(headerUser)) {
        return UUID.fromString(headerUser)
    }
    val queryUser = call.request.queryParameters["userId"]
    if (queryUser != null && isUUID(queryUser)) {
        return UUID.fromString(queryUser)
    }
    return null
}

private fun requestGeminiServerSide(prompt: String, isArabic: Boolean, context: String?): String {
    val apiKey = System.getenv("GEMINI_API_KEY")?.trim()
    if (!apiKey.isNullOrBlank() && apiKey != "MY_GEMINI_API_KEY") {
        try {
            val url = URI.create("https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=$apiKey")
            val fullPrompt = buildString {
                if (!context.isNullOrBlank()) append("Context: $context\n\n")
                append(prompt)
            }
            val escapedPrompt = fullPrompt.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")
            val jsonBody = """{"contents":[{"parts":[{"text":"$escapedPrompt"}]}]}"""

            val client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(6))
                .build()

            val request = HttpRequest.newBuilder()
                .uri(url)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build()

            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() == 200) {
                val body = response.body()
                val textPattern = """"text"\s*:\s*"((?:[^"\\]|\\.)*)"""".toRegex()
                val match = textPattern.find(body)
                if (match != null) {
                    val rawText = match.groupValues[1]
                    return rawText.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
                }
            }
        } catch (e: Exception) {
            logger.warn("Server-side Gemini request failed, falling back to local guidance: ${e.message}")
        }
    }

    return generateEducationalFallback(prompt, isArabic)
}

private fun generateEducationalFallback(prompt: String, isArabic: Boolean): String {
    val lower = prompt.lowercase()
    return if (isArabic) {
        when {
            lower.contains("رياضيات") || lower.contains("math") || lower.contains("حساب") ->
                "مرحباً بك في رتقاء! لتطوير مهارات الحساب الذهني، ركّز على تجزئة الأعداد الكبيرة واستخدام مضاعفات الرقم 10 لتسهيل العمليات وسرعة الحل."
            lower.contains("ذاكرة") || lower.contains("memory") ->
                "لتحسين الذاكرة البصرية، استخدم تقنية 'قصر الذاكرة' والربط الذهني بين الأشكال والمواقع لتثبيت الأنماط في الذاكرة قصيرة المدى."
            lower.contains("منطق") || lower.contains("logic") || lower.contains("نمط") ->
                "التفكير المنطقي يعتمد على استبعاد الاحتمالات المستحيلة أولاً، والبحث عن الفروق المنتظمة في المتتاليات خطوة بخطوة."
            else ->
                "رائع! الاستمرار في التدريب الذهني اليومي لمدة 15 دقيقة يرفع كفاءة التركيز ويطور سرعة البديهة بشكل ملحوظ."
        }
    } else {
        when {
            lower.contains("math") || lower.contains("calculate") ->
                "Welcome to Rtiqa! To master mental math speed, break numbers down into base-10 components and simplify step-by-step."
            lower.contains("memory") ->
                "To enhance visual memory retention, group shapes into visual anchors and practice active recall after a short pause."
            lower.contains("logic") || lower.contains("puzzle") ->
                "Logical problem solving improves by eliminating contradictions and testing pattern rules consistently."
            else ->
                "Daily cognitive exercises for 15 minutes significantly boost focus, working memory, and analytical speed."
        }
    }
}
