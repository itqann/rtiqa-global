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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    transactionRunner: (suspend (suspend (Connection) -> Any?) -> Any?)? = null,
    aiGenerator: suspend (AiGenerateRequest) -> String = { request ->
        withContext(Dispatchers.IO) { requestGeminiServerSide(request.prompt, request.isArabic, request.context) }
    }
) {
    val runTransaction: suspend (suspend (Connection) -> Any?) -> Any? =
        transactionRunner ?: { block -> DatabaseFactory.transaction(block) }

    // 1. AI Assistant Generation (Server-Side Proxy - protects GEMINI_API_KEY from APK/client exposure)
    val aiBudget = AiRequestBudget()
    authenticate(authProvider) {
      route("/api/v1/ai") {
        post("/generate") {
            val userId = extractUserId(call)
            if (userId == null) {
                call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
                return@post
            }
            val request = try {
                call.receiveNullable<AiGenerateRequest>()
            } catch (e: Exception) {
                null
            }

            if (request == null || request.prompt.isBlank() || request.prompt.length > 4000 || (request.context?.length ?: 0) > 4000) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    mapOf("error" to "Prompt must be nonblank and prompt/context must not exceed 4000 characters each")
                )
                return@post
            }

            if (!aiBudget.tryAcquire(userId)) {
                call.respond(HttpStatusCode.TooManyRequests, mapOf("error" to "AI request limit reached"))
                return@post
            }
            val resultText = aiGenerator(request)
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

    }

    // 2. User Synchronization, Privacy, Child Protection & Account Lifecycle
    authenticate(authProvider) {
        route("/api/v1/user") {

            // GET /api/v1/user/profile
            get("/profile") {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "Authentication required.")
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
                        call.respond(HttpStatusCode.NotFound, mapOf("error" to "User profile not found"))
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

                if (!safetyDto.isChildMode || safetyDto.parentConsentVerified || safetyDto.contentFilterLevel != "STRICT" || safetyDto.maxDailyMinutes !in 5..60) {
                    call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Only stricter child protection settings are accepted without verified guardian authorization"))
                    return@put
                }

                try {
                    val updated = runTransaction { conn ->
                        userSyncRepository.updateChildSafety(conn, userId, safetyDto)
                    } as? ChildSafetyDto

                    if (updated == null) {
                        call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Child safety settings were not saved"))
                    } else {
                        call.respond(HttpStatusCode.OK, updated)
                    }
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

                // Full deletion requires verified identity-provider removal and session revocation.
                // Do not report success or partially delete application records before that workflow exists.
                call.respond(HttpStatusCode.ServiceUnavailable, DeleteAccountResponseDto(false, "Account deletion is not yet available; contact support for a verified deletion request."))
            }
        }

        // POST /api/v1/sync (Offline Sync Engine)
        route("/api/v1/sync") {
            post {
                val userId = extractUserId(call)
                if (userId == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
                    return@post
                }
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

                if (!isUUID(payload.userId) || UUID.fromString(payload.userId) != userId) {
                    call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Sync identity does not match the authenticated account"))
                    return@post
                }
                if (payload.progressUpdates.size > 100) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Too many sync updates"))
                    return@post
                }
                try {
                    val response = runTransaction { conn ->
                        userSyncRepository.processSyncPayload(conn, payload.copy(userId = userId.toString()))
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
    val subject = call.principal<JWTPrincipal>()?.payload?.subject
    return if (isUUID(subject)) UUID.fromString(subject) else null
}

/** Bounded per-instance guard; deployment also needs a shared quota across replicas. */
private class AiRequestBudget {
    private var window = System.nanoTime()
    private var total = 0
    private val counts = mutableMapOf<UUID, Int>()

    @Synchronized
    fun tryAcquire(userId: UUID): Boolean {
        val now = System.nanoTime()
        if (now - window >= 60_000_000_000L) {
            window = now
            total = 0
            counts.clear()
        }
        val used = counts[userId] ?: 0
        if (used >= 6 || total >= 60) return false
        counts[userId] = used + 1
        total++
        return true
    }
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
