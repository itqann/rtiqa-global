package com.rtiqa.backend.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.Closeable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class AiGenerateRequest(
    val prompt: String = "",
    val isArabic: Boolean = true,
    val context: String? = null,
    val ageGroup: String? = null
)

@Serializable
data class AiGenerateResponse(
    val text: String,
    val model: String,
    val isServerProcessed: Boolean = true
)

@Serializable
data class AiErrorResponse(
    val error: String,
    val message: String
)

enum class AiAgeTier(
    val safetyThreshold: String,
    val maxTokensCap: Int
) {
    KIDS("BLOCK_LOW_AND_ABOVE", 380),
    JUNIORS("BLOCK_LOW_AND_ABOVE", 480),
    TEENS("BLOCK_LOW_AND_ABOVE", 620),
    ADULTS("BLOCK_MEDIUM_AND_ABOVE", 1024);

    companion object {
        /**
         * Server-authoritative resolution: a GUARDIAN-cleared minor account can NEVER escalate
         * to ADULTS even if the client sends ageGroup = "ADULTS". Clients may only request a
         * stricter/simpler tier than their verified clearance allows.
         */
        fun resolve(clearanceKind: String?, requestedAgeGroup: String?): AiAgeTier {
            val normalized = requestedAgeGroup?.trim()?.uppercase()
            val requested = when (normalized) {
                "KIDS", "CHILD", "EARLY", "PRIMARY" -> KIDS
                "JUNIORS", "JUNIOR", "MIDDLE" -> JUNIORS
                "TEENS", "TEEN", "SECONDARY", "HIGH_SCHOOL" -> TEENS
                "ADULTS", "ADULT", "UNIVERSITY", "VOCATIONAL" -> ADULTS
                else -> null
            }
            val isGuardianMinor = clearanceKind.equals("GUARDIAN", ignoreCase = true)
            if (isGuardianMinor) {
                return when (requested) {
                    KIDS -> KIDS
                    JUNIORS -> JUNIORS
                    else -> TEENS
                }
            }
            return requested ?: TEENS
        }
    }
}

sealed interface AiAccessStatus {
    data class Allowed(val clearanceKind: String? = "ADULT") : AiAccessStatus
    data object SafeguardingDenied : AiAccessStatus
    data object DailyUsageExceeded : AiAccessStatus
    data object Unavailable : AiAccessStatus

    companion object {
        val ALLOWED: AiAccessStatus = Allowed("ADULT")
        val SAFEGUARDING_DENIED: AiAccessStatus = SafeguardingDenied
        val DAILY_USAGE_EXCEEDED: AiAccessStatus = DailyUsageExceeded
        val UNAVAILABLE: AiAccessStatus = Unavailable
    }
}

data class AiOrgQuotaOverride(
    val dailyLimit: Int,
    val perMinuteUserLimit: Int? = null
)

data class AiQuotaPolicy(
    val userDailyLimit: Int = DEFAULT_USER_DAILY_LIMIT,
    val userPerMinuteLimit: Int = DEFAULT_USER_PER_MINUTE_LIMIT,
    val orgDailyLimit: Int = DEFAULT_ORG_DAILY_LIMIT,
    val globalDailyLimit: Int = DEFAULT_GLOBAL_DAILY_LIMIT,
    val globalPerMinuteLimit: Int = DEFAULT_GLOBAL_PER_MINUTE_LIMIT,
    val orgOverrides: Map<String, AiOrgQuotaOverride> = emptyMap()
) {
    fun effectiveOrgDailyLimit(orgId: String?): Int {
        if (orgId.isNullOrBlank()) return orgDailyLimit
        return orgOverrides[orgId]?.dailyLimit ?: orgDailyLimit
    }

    fun effectiveUserPerMinuteLimit(orgId: String?): Int {
        if (orgId.isNullOrBlank()) return userPerMinuteLimit
        return orgOverrides[orgId]?.perMinuteUserLimit ?: userPerMinuteLimit
    }

    companion object {
        const val DEFAULT_USER_DAILY_LIMIT = 20
        const val DEFAULT_USER_PER_MINUTE_LIMIT = 5
        const val DEFAULT_ORG_DAILY_LIMIT = 500
        const val DEFAULT_GLOBAL_DAILY_LIMIT = 500
        const val DEFAULT_GLOBAL_PER_MINUTE_LIMIT = 120
        const val MAX_CONFIG_LIMIT = 10_000_000

        /**
         * Parses comma-separated institutional overrides: "orgUuid:orgDaily:userPerMin,..."
         * allowing schools/universities to scale independently without redeploying code.
         */
        fun parseOrgOverrides(raw: String?): Map<String, AiOrgQuotaOverride> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.split(',')
                .mapNotNull { entry ->
                    val parts = entry.trim().split(':')
                    if (parts.size < 2) return@mapNotNull null
                    val orgId = parts[0].trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val daily = parts[1].trim().toIntOrNull()?.takeIf { it in 1..MAX_CONFIG_LIMIT } ?: return@mapNotNull null
                    val perMin = parts.getOrNull(2)?.trim()?.toIntOrNull()?.takeIf { it in 1..MAX_CONFIG_LIMIT }
                    orgId to AiOrgQuotaOverride(dailyLimit = daily, perMinuteUserLimit = perMin)
                }
                .toMap()
        }
    }
}

data class AiQuotaCheckResult(
    val decision: AiQuotaDecision,
    val remainingUserDaily: Int = 0,
    val resetEpochSeconds: Long = 0L
)

enum class AiQuotaDecision {
    ALLOWED,
    USER_PER_MINUTE_EXCEEDED,
    USER_DAILY_EXCEEDED,
    ORG_DAILY_EXCEEDED,
    GLOBAL_PER_MINUTE_EXCEEDED,
    GLOBAL_DAILY_EXCEEDED
}

/**
 * Pluggable quota store abstraction so multi-instance Cloud Run deployments can swap in
 * a shared Redis/PostgreSQL store without changing AiTutorService or routes.
 */
interface AiQuotaStore {
    val modeName: String
    fun consume(userId: String, orgId: String?, policy: AiQuotaPolicy, now: Instant): AiQuotaCheckResult
}

class InMemoryAiQuotaStore : AiQuotaStore {
    override val modeName: String = "IN_MEMORY_CONFIGURABLE"

    private class DailyBucket(val dayUtc: LocalDate, val used: AtomicInteger = AtomicInteger(0))
    private class MinuteBucket(val epochMinute: Long, val used: AtomicInteger = AtomicInteger(0))

    private val userDailyBuckets = ConcurrentHashMap<String, DailyBucket>()
    private val userMinuteBuckets = ConcurrentHashMap<String, MinuteBucket>()
    private val orgDailyBuckets = ConcurrentHashMap<String, DailyBucket>()
    private val lock = Any()
    private var globalDayUtc: LocalDate = LocalDate.EPOCH
    private var globalDailyUsed = 0
    private var globalEpochMinute: Long = -1L
    private var globalMinuteUsed = 0

    override fun consume(userId: String, orgId: String?, policy: AiQuotaPolicy, now: Instant): AiQuotaCheckResult {
        val today = now.atZone(ZoneOffset.UTC).toLocalDate()
        val currentMinute = now.epochSecond / 60L
        val resetEpoch = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond()

        pruneIfNeeded(today, currentMinute)

        synchronized(lock) {
            if (globalDayUtc != today) {
                globalDayUtc = today
                globalDailyUsed = 0
            }
            if (globalEpochMinute != currentMinute) {
                globalEpochMinute = currentMinute
                globalMinuteUsed = 0
            }

            val userMinBucket = userMinuteBuckets.compute(userId) { _, e ->
                if (e == null || e.epochMinute != currentMinute) MinuteBucket(currentMinute) else e
            }!!
            val userMinLimit = policy.effectiveUserPerMinuteLimit(orgId)
            if (userMinBucket.used.get() >= userMinLimit) {
                val rem = (policy.userDailyLimit - currentDailyCount(userDailyBuckets, userId, today)).coerceAtLeast(0)
                return AiQuotaCheckResult(AiQuotaDecision.USER_PER_MINUTE_EXCEEDED, rem, (currentMinute + 1) * 60L)
            }

            val userDayBucket = userDailyBuckets.compute(userId) { _, e ->
                if (e == null || e.dayUtc != today) DailyBucket(today) else e
            }!!
            if (userDayBucket.used.get() >= policy.userDailyLimit) {
                return AiQuotaCheckResult(AiQuotaDecision.USER_DAILY_EXCEEDED, 0, resetEpoch)
            }

            val orgBucket = orgId?.takeIf { it.isNotBlank() }?.let { id ->
                orgDailyBuckets.compute(id) { _, e ->
                    if (e == null || e.dayUtc != today) DailyBucket(today) else e
                }!!
            }
            if (orgBucket != null && orgBucket.used.get() >= policy.effectiveOrgDailyLimit(orgId)) {
                val rem = (policy.userDailyLimit - userDayBucket.used.get()).coerceAtLeast(0)
                return AiQuotaCheckResult(AiQuotaDecision.ORG_DAILY_EXCEEDED, rem, resetEpoch)
            }

            if (globalMinuteUsed >= policy.globalPerMinuteLimit) {
                val rem = (policy.userDailyLimit - userDayBucket.used.get()).coerceAtLeast(0)
                return AiQuotaCheckResult(AiQuotaDecision.GLOBAL_PER_MINUTE_EXCEEDED, rem, (currentMinute + 1) * 60L)
            }
            if (globalDailyUsed >= policy.globalDailyLimit) {
                val rem = (policy.userDailyLimit - userDayBucket.used.get()).coerceAtLeast(0)
                return AiQuotaCheckResult(AiQuotaDecision.GLOBAL_DAILY_EXCEEDED, rem, resetEpoch)
            }

            userMinBucket.used.incrementAndGet()
            val newDaily = userDayBucket.used.incrementAndGet()
            orgBucket?.used?.incrementAndGet()
            globalMinuteUsed++
            globalDailyUsed++

            return AiQuotaCheckResult(
                decision = AiQuotaDecision.ALLOWED,
                remainingUserDaily = (policy.userDailyLimit - newDaily).coerceAtLeast(0),
                resetEpochSeconds = resetEpoch
            )
        }
    }

    private fun currentDailyCount(map: ConcurrentHashMap<String, DailyBucket>, key: String, today: LocalDate): Int {
        val existing = map[key] ?: return 0
        return if (existing.dayUtc == today) existing.used.get() else 0
    }

    private fun pruneIfNeeded(today: LocalDate, currentMinute: Long) {
        if (userDailyBuckets.size > MAX_TRACKED_BUCKETS) {
            userDailyBuckets.entries.removeIf { it.value.dayUtc != today }
        }
        if (orgDailyBuckets.size > MAX_TRACKED_BUCKETS) {
            orgDailyBuckets.entries.removeIf { it.value.dayUtc != today }
        }
        if (userMinuteBuckets.size > MAX_TRACKED_BUCKETS) {
            userMinuteBuckets.entries.removeIf { it.value.epochMinute < currentMinute }
        }
    }

    companion object {
        private const val MAX_TRACKED_BUCKETS = 1000
    }
}

data class AiTutorConfig(
    val enabled: Boolean = false,
    val apiKey: String = "",
    val model: String = "",
    val dailyLimitPerUser: Int = AiQuotaPolicy.DEFAULT_USER_DAILY_LIMIT,
    val perMinuteLimitPerUser: Int = AiQuotaPolicy.DEFAULT_USER_PER_MINUTE_LIMIT,
    val orgDailyLimit: Int = AiQuotaPolicy.DEFAULT_ORG_DAILY_LIMIT,
    val globalDailyLimit: Int = AiQuotaPolicy.DEFAULT_GLOBAL_DAILY_LIMIT,
    val globalPerMinuteLimit: Int = AiQuotaPolicy.DEFAULT_GLOBAL_PER_MINUTE_LIMIT,
    val orgQuotaOverrides: Map<String, AiOrgQuotaOverride> = emptyMap(),
    val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS
) {
    val quotaPolicy: AiQuotaPolicy
        get() = AiQuotaPolicy(
            userDailyLimit = dailyLimitPerUser,
            userPerMinuteLimit = perMinuteLimitPerUser,
            orgDailyLimit = orgDailyLimit,
            globalDailyLimit = globalDailyLimit,
            globalPerMinuteLimit = globalPerMinuteLimit,
            orgOverrides = orgQuotaOverrides
        )

    val isConfigured: Boolean
        get() = enabled &&
            apiKey.isNotBlank() &&
            MODEL_NAME_REGEX.matches(model) &&
            dailyLimitPerUser in 1..AiQuotaPolicy.MAX_CONFIG_LIMIT &&
            perMinuteLimitPerUser in 1..AiQuotaPolicy.MAX_CONFIG_LIMIT &&
            orgDailyLimit in 1..AiQuotaPolicy.MAX_CONFIG_LIMIT &&
            globalDailyLimit in 1..AiQuotaPolicy.MAX_CONFIG_LIMIT &&
            globalPerMinuteLimit in 1..AiQuotaPolicy.MAX_CONFIG_LIMIT &&
            maxOutputTokens in MIN_OUTPUT_TOKENS..MAX_OUTPUT_TOKENS

    companion object {
        const val MIN_OUTPUT_TOKENS = 128
        const val DEFAULT_MAX_OUTPUT_TOKENS = 700
        const val MAX_OUTPUT_TOKENS = 1024
        const val MAX_PROMPT_LENGTH = 2000
        const val MAX_CONTEXT_LENGTH = 1000
        private val MODEL_NAME_REGEX = Regex("^[a-z0-9][a-z0-9.-]{2,63}$")

        fun fromEnvironment(env: (String) -> String? = System::getenv): AiTutorConfig {
            val enabled = env("ENABLE_SERVER_AI_TUTOR")?.trim().equals("true", ignoreCase = true)
            val apiKey = env("GEMINI_API_KEY")?.trim().orEmpty()
            val model = env("GEMINI_MODEL")?.trim().orEmpty()
            val dailyLimit = (env("AI_QUOTA_USER_DAILY_DEFAULT") ?: env("AI_TUTOR_DAILY_LIMIT"))
                ?.trim()?.toIntOrNull()?.coerceIn(1, AiQuotaPolicy.MAX_CONFIG_LIMIT)
                ?: AiQuotaPolicy.DEFAULT_USER_DAILY_LIMIT
            val perMinuteLimit = (env("AI_QUOTA_USER_MINUTE_DEFAULT") ?: env("AI_TUTOR_PER_MINUTE_LIMIT"))
                ?.trim()?.toIntOrNull()?.coerceIn(1, AiQuotaPolicy.MAX_CONFIG_LIMIT)
                ?: AiQuotaPolicy.DEFAULT_USER_PER_MINUTE_LIMIT
            val orgDailyLimit = env("AI_QUOTA_ORG_DAILY_DEFAULT")
                ?.trim()?.toIntOrNull()?.coerceIn(1, AiQuotaPolicy.MAX_CONFIG_LIMIT)
                ?: AiQuotaPolicy.DEFAULT_ORG_DAILY_LIMIT
            val globalDailyLimit = (env("AI_QUOTA_GLOBAL_DAILY_DEFAULT") ?: env("AI_TUTOR_GLOBAL_DAILY_LIMIT"))
                ?.trim()?.toIntOrNull()?.coerceIn(1, AiQuotaPolicy.MAX_CONFIG_LIMIT)
                ?: AiQuotaPolicy.DEFAULT_GLOBAL_DAILY_LIMIT
            val globalPerMinuteLimit = env("AI_QUOTA_GLOBAL_MINUTE_DEFAULT")
                ?.trim()?.toIntOrNull()?.coerceIn(1, AiQuotaPolicy.MAX_CONFIG_LIMIT)
                ?: AiQuotaPolicy.DEFAULT_GLOBAL_PER_MINUTE_LIMIT
            val maxOutputTokens = env("AI_TUTOR_MAX_OUTPUT_TOKENS")?.trim()?.toIntOrNull()
                ?.coerceIn(MIN_OUTPUT_TOKENS, MAX_OUTPUT_TOKENS)
                ?: DEFAULT_MAX_OUTPUT_TOKENS
            return AiTutorConfig(
                enabled = enabled,
                apiKey = apiKey,
                model = model,
                dailyLimitPerUser = dailyLimit,
                perMinuteLimitPerUser = perMinuteLimit,
                orgDailyLimit = orgDailyLimit,
                globalDailyLimit = globalDailyLimit,
                globalPerMinuteLimit = globalPerMinuteLimit,
                orgQuotaOverrides = AiQuotaPolicy.parseOrgOverrides(env("AI_QUOTA_ORG_OVERRIDES")),
                maxOutputTokens = maxOutputTokens
            )
        }
    }
}

sealed interface AiUpstreamResult {
    data class Success(val text: String, val model: String) : AiUpstreamResult
    data object SafetyBlocked : AiUpstreamResult
    data object Timeout : AiUpstreamResult
    data object Failure : AiUpstreamResult
}

data class AiRateLimitHeaders(
    val remainingUserDaily: Int,
    val resetEpochSeconds: Long
)

sealed interface AiTutorOutcome {
    data class Success(val response: AiGenerateResponse, val rateLimit: AiRateLimitHeaders? = null) : AiTutorOutcome
    data class Disabled(val error: AiErrorResponse) : AiTutorOutcome
    data class AccessDenied(val error: AiErrorResponse) : AiTutorOutcome
    data class AccessUnavailable(val error: AiErrorResponse) : AiTutorOutcome
    data class InvalidRequest(val error: AiErrorResponse) : AiTutorOutcome
    data class RateLimited(val error: AiErrorResponse, val rateLimit: AiRateLimitHeaders? = null) : AiTutorOutcome
    data class SafetyBlocked(val error: AiErrorResponse) : AiTutorOutcome
    data class UpstreamError(val statusCode: Int, val error: AiErrorResponse) : AiTutorOutcome
}

data class AiUpstreamCall(
    val prompt: String,
    val isArabic: Boolean,
    val context: String?,
    val model: String,
    val apiKey: String,
    val ageTier: AiAgeTier,
    val maxOutputTokens: Int
)

class AiTutorService(
    private val config: AiTutorConfig,
    private val clock: () -> Instant = Instant::now,
    private val quotaStore: AiQuotaStore = InMemoryAiQuotaStore(),
    private val accessGuard: suspend (userId: String, orgId: String?) -> AiAccessStatus = { _, _ -> AiAccessStatus.ALLOWED },
    private val upstreamCaller: suspend (prompt: String, isArabic: Boolean, context: String?, model: String, apiKey: String) -> AiUpstreamResult =
        { _, _, _, _, _ -> AiUpstreamResult.Failure },
    private val tierAwareCaller: (suspend (AiUpstreamCall) -> AiUpstreamResult)? = null
) : Closeable {

    private val effectiveCaller: suspend (AiUpstreamCall) -> AiUpstreamResult =
        tierAwareCaller ?: if (upstreamCaller === DEFAULT_UNUSED_CALLER) defaultCaller()
        else { call -> upstreamCaller(call.prompt, call.isArabic, call.context, call.model, call.apiKey) }

    val isConfigured: Boolean
        get() = config.isConfigured

    val quotaMode: String
        get() = quotaStore.modeName

    suspend fun generate(
        userId: String,
        request: AiGenerateRequest,
        organizationId: String? = null
    ): AiTutorOutcome {
        if (!config.isConfigured) {
            return AiTutorOutcome.Disabled(
                AiErrorResponse(
                    error = "AI_TUTOR_DISABLED",
                    message = if (request.isArabic) {
                        "خدمة المعلم الذكي السحابية معطلة حالياً بانتظار تفعيلها وضبط مفتاح الخادم."
                    } else {
                        "Cloud AI Tutor is currently disabled until server enablement and credentials are configured."
                    }
                )
            )
        }

        val prompt = sanitizeText(request.prompt)
        if (prompt.isEmpty() || prompt.length > AiTutorConfig.MAX_PROMPT_LENGTH) {
            return AiTutorOutcome.InvalidRequest(
                AiErrorResponse(
                    error = "INVALID_PROMPT",
                    message = if (request.isArabic) {
                        "يجب أن يكون السؤال بين حرف واحد و${AiTutorConfig.MAX_PROMPT_LENGTH} حرف."
                    } else {
                        "Prompt must be between 1 and ${AiTutorConfig.MAX_PROMPT_LENGTH} characters."
                    }
                )
            )
        }

        val sanitizedContext = request.context?.let(::sanitizeText)?.takeIf { it.isNotEmpty() }
        if (sanitizedContext != null && sanitizedContext.length > AiTutorConfig.MAX_CONTEXT_LENGTH) {
            return AiTutorOutcome.InvalidRequest(
                AiErrorResponse(
                    error = "INVALID_CONTEXT",
                    message = if (request.isArabic) {
                        "السياق المرسل يتجاوز الحد المسموح به."
                    } else {
                        "Context exceeds the maximum allowed length."
                    }
                )
            )
        }

        // Fail-closed safeguarding check: active session, adult/guardian consent, tenant membership, usage limit.
        val clearanceKind = when (val access = accessGuard(userId, organizationId)) {
            is AiAccessStatus.Allowed -> access.clearanceKind
            AiAccessStatus.SafeguardingDenied -> return AiTutorOutcome.AccessDenied(
                AiErrorResponse(
                    error = "AI_SAFEGUARDING_REQUIRED",
                    message = if (request.isArabic) {
                        "تتطلب خدمة المعلم الذكي جلسة نشطة وموافقة سلامة/ولي أمر سارية."
                    } else {
                        "AI Tutor requires an active session and valid adult or guardian safeguarding clearance."
                    }
                )
            )
            AiAccessStatus.DailyUsageExceeded -> return AiTutorOutcome.RateLimited(
                AiErrorResponse(
                    error = "LEARNING_USAGE_LIMIT_REACHED",
                    message = if (request.isArabic) {
                        "تم بلوغ حد الاستخدام اليومي المسموح للتعلم."
                    } else {
                        "Daily permitted learning usage limit has been reached."
                    }
                )
            )
            AiAccessStatus.Unavailable -> return AiTutorOutcome.AccessUnavailable(
                AiErrorResponse(
                    error = "AI_ACCESS_CHECK_FAILED",
                    message = if (request.isArabic) {
                        "تعذر التحقق من صلاحيات السلامة حالياً. حاول لاحقاً."
                    } else {
                        "Unable to verify safeguarding eligibility right now. Please try again later."
                    }
                )
            )
        }

        val quotaResult = quotaStore.consume(userId, organizationId, config.quotaPolicy, clock())
        val rateHeaders = AiRateLimitHeaders(quotaResult.remainingUserDaily, quotaResult.resetEpochSeconds)
        when (quotaResult.decision) {
            AiQuotaDecision.ALLOWED -> Unit
            AiQuotaDecision.USER_PER_MINUTE_EXCEEDED -> return AiTutorOutcome.RateLimited(
                AiErrorResponse(
                    error = "AI_RATE_LIMITED",
                    message = if (request.isArabic) {
                        "عدد الطلبات مرتفع خلال هذه الدقيقة. انتظر لحظة ثم حاول مجدداً."
                    } else {
                        "Too many requests this minute. Please wait briefly and try again."
                    }
                ),
                rateLimit = rateHeaders
            )
            AiQuotaDecision.USER_DAILY_EXCEEDED -> return AiTutorOutcome.RateLimited(
                AiErrorResponse(
                    error = "AI_QUOTA_EXCEEDED",
                    message = if (request.isArabic) {
                        "تم بلوغ الحد اليومي لطلبات المعلم الذكي. حاول مرة أخرى غداً."
                    } else {
                        "Daily AI Tutor limit reached. Please try again tomorrow."
                    }
                ),
                rateLimit = rateHeaders
            )
            AiQuotaDecision.ORG_DAILY_EXCEEDED -> return AiTutorOutcome.RateLimited(
                AiErrorResponse(
                    error = "AI_ORG_QUOTA_EXCEEDED",
                    message = if (request.isArabic) {
                        "تم بلوغ الحصة اليومية المخصصة لمؤسستك التعليمية. حاول مجدداً غداً."
                    } else {
                        "Your institution's daily AI Tutor quota has been reached. Please try again tomorrow."
                    }
                ),
                rateLimit = rateHeaders
            )
            AiQuotaDecision.GLOBAL_PER_MINUTE_EXCEEDED, AiQuotaDecision.GLOBAL_DAILY_EXCEEDED -> return AiTutorOutcome.RateLimited(
                AiErrorResponse(
                    error = "AI_GLOBAL_BUDGET_REACHED",
                    message = if (request.isArabic) {
                        "تم بلوغ السقف التشغيلي الحالي لخدمة المعلم الذكي. حاول مرة أخرى لاحقاً."
                    } else {
                        "The current AI Tutor operational capacity limit has been reached. Please try again later."
                    }
                ),
                rateLimit = rateHeaders
            )
        }

        val ageTier = AiAgeTier.resolve(clearanceKind, request.ageGroup)
        val effectiveMaxTokens = minOf(config.maxOutputTokens, ageTier.maxTokensCap)

        val call = AiUpstreamCall(
            prompt = prompt,
            isArabic = request.isArabic,
            context = sanitizedContext,
            model = config.model,
            apiKey = config.apiKey,
            ageTier = ageTier,
            maxOutputTokens = effectiveMaxTokens
        )

        return when (val result = effectiveCaller(call)) {
            is AiUpstreamResult.Success -> {
                val text = result.text.trim()
                if (text.isEmpty()) {
                    AiTutorOutcome.UpstreamError(
                        statusCode = 502,
                        error = AiErrorResponse(
                            error = "AI_EMPTY_RESPONSE",
                            message = if (request.isArabic) {
                                "تعذر توليد إجابة تعليمية مناسبة حالياً."
                            } else {
                                "Unable to generate a valid educational response right now."
                            }
                        )
                    )
                } else {
                    AiTutorOutcome.Success(
                        response = AiGenerateResponse(
                            text = text,
                            model = result.model,
                            isServerProcessed = true
                        ),
                        rateLimit = rateHeaders
                    )
                }
            }
            AiUpstreamResult.SafetyBlocked -> AiTutorOutcome.SafetyBlocked(
                AiErrorResponse(
                    error = "AI_SAFETY_BLOCKED",
                    message = if (request.isArabic) {
                        "تعذر الرد على هذا السؤال ضمن ضوابط السلامة التعليمية. أعد صياغته بأسلوب دراسي مناسب."
                    } else {
                        "This request could not be answered under educational safety guidelines. Please rephrase it."
                    }
                )
            )
            AiUpstreamResult.Timeout -> AiTutorOutcome.UpstreamError(
                statusCode = 504,
                error = AiErrorResponse(
                    error = "AI_UPSTREAM_TIMEOUT",
                    message = if (request.isArabic) {
                        "انتهت مهلة الاتصال بخدمة المعلم الذكي."
                    } else {
                        "The AI Tutor request timed out."
                    }
                )
            )
            AiUpstreamResult.Failure -> AiTutorOutcome.UpstreamError(
                statusCode = 502,
                error = AiErrorResponse(
                    error = "AI_UPSTREAM_FAILURE",
                    message = if (request.isArabic) {
                        "تعذر الوصول إلى خدمة المعلم الذكي السحابية حالياً."
                    } else {
                        "Unable to reach the cloud AI Tutor service right now."
                    }
                )
            )
        }
    }

    override fun close() {
        defaultClient?.close()
        defaultClient = null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val BLOCKED_FINISH_REASONS = setOf(
            "SAFETY",
            "RECITATION",
            "BLOCKLIST",
            "PROHIBITED_CONTENT",
            "SPII"
        )
        private val SAFETY_CATEGORIES = listOf(
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
            "HARM_CATEGORY_DANGEROUS_CONTENT"
        )
        private val DEFAULT_UNUSED_CALLER: suspend (String, Boolean, String?, String, String) -> AiUpstreamResult =
            { _, _, _, _, _ -> AiUpstreamResult.Failure }
        private var defaultClient: HttpClient? = null

        fun fromEnvironment(
            env: (String) -> String? = System::getenv,
            quotaStore: AiQuotaStore = InMemoryAiQuotaStore(),
            accessGuard: suspend (userId: String, orgId: String?) -> AiAccessStatus = { _, _ -> AiAccessStatus.ALLOWED }
        ): AiTutorService {
            return AiTutorService(
                config = AiTutorConfig.fromEnvironment(env),
                quotaStore = quotaStore,
                accessGuard = accessGuard,
                upstreamCaller = DEFAULT_UNUSED_CALLER
            )
        }

        internal fun sanitizeText(raw: String): String {
            return raw.filter { ch ->
                when {
                    ch == '\n' || ch == '\t' -> true
                    ch.code < 0x20 || ch.code == 0x7F -> false
                    ch in '\u202A'..'\u202E' -> false
                    ch in '\u2066'..'\u2069' -> false
                    else -> true
                }
            }.trim()
        }

        private fun getOrCreateClient(): HttpClient {
            return defaultClient ?: synchronized(this) {
                defaultClient ?: HttpClient(CIO) {
                    install(HttpTimeout) {
                        connectTimeoutMillis = 5_000
                        requestTimeoutMillis = 20_000
                        socketTimeoutMillis = 20_000
                    }
                }.also { defaultClient = it }
            }
        }

        internal fun systemInstructionForTier(isArabic: Boolean, ageTier: AiAgeTier): String {
            return if (isArabic) {
                when (ageTier) {
                    AiAgeTier.KIDS ->
                        "أنت معلم تربوي ودود وآمن للأطفال في منصة رتقاء العالمي. استخدم جملاً قصيرة جداً وكلمات بسيطة ومثالاً ملموساً واحداً من الحياة اليومية، واختم بسؤال ممتع قصير. يُمنع منعاً باتاً طلب أي بيانات شخصية أو مشاركة روابط خارجية أو أي محتوى غير مناسب للأطفال."
                    AiAgeTier.JUNIORS ->
                        "أنت معلم تعليمي آمن لطلاب المرحلة الابتدائية العليا والإعدادية في منصة رتقاء العالمي. اشرح الفكرة بخطوات واضحة مع مثال تطبيقي واحد، واختم بسؤال سريع للتحقق من الفهم. لا تطلب بيانات شخصية ولا تقدم روابط خارجية أو محتوى غير مناسب للقاصرين."
                    AiAgeTier.TEENS ->
                        "أنت معلم تعليمي آمن لطلاب المرحلة الثانوية في منصة رتقاء العالمي. اشرح المفهوم بوضوح ومنهجية مع مثال عملي، ثم اختم بسؤال تقويمي قصير. لا تطلب بيانات شخصية ولا تقدم محتوى غير مناسب للقاصرين."
                    AiAgeTier.ADULTS ->
                        "أنت معلم أكاديمي ومهني في منصة رتقاء العالمي للطلاب الجامعيين والمتعلمين البالغين. اشرح المفاهيم بدقة ووضوح مع مثال عملي وتدرج منطقي، واختم بسؤال للتحقق من الفهم. لا تطلب بيانات شخصية حساسة."
                }
            } else {
                when (ageTier) {
                    AiAgeTier.KIDS ->
                        "You are a warm, child-safe tutor on Rtiqa Global for young kids. Use very short sentences, simple words, and one everyday example, ending with one fun check question. Never ask for personal data, share external links, or produce anything unsuitable for children."
                    AiAgeTier.JUNIORS ->
                        "You are a safe educational tutor on Rtiqa Global for junior students. Explain step-by-step with one practical example and finish with one quick check question. Never ask for personal data, external links, or content unsuitable for minors."
                    AiAgeTier.TEENS ->
                        "You are a safe educational tutor on Rtiqa Global for secondary students. Explain clearly with structured reasoning and one practical example, then end with one short review question. Never ask for personal data or produce inappropriate content."
                    AiAgeTier.ADULTS ->
                        "You are an academic and vocational tutor on Rtiqa Global for university and adult learners. Explain accurately with clear structure and a practical example, ending with a brief check-for-understanding question. Never request sensitive personal data."
                }
            }
        }

        internal fun buildRequestPayload(
            prompt: String,
            isArabic: Boolean,
            context: String?,
            maxOutputTokens: Int = AiTutorConfig.DEFAULT_MAX_OUTPUT_TOKENS,
            ageTier: AiAgeTier = AiAgeTier.TEENS
        ): String {
            val instruction = systemInstructionForTier(isArabic, ageTier)
            val userText = if (context.isNullOrBlank()) prompt else "Lesson context:\n$context\n\nQuestion:\n$prompt"
            val effectiveTokens = minOf(maxOutputTokens, ageTier.maxTokensCap)
            val payload = buildJsonObject {
                put("systemInstruction", buildJsonObject {
                    put("parts", JsonArray(listOf(buildJsonObject { put("text", instruction) })))
                })
                put("contents", JsonArray(listOf(buildJsonObject {
                    put("role", "user")
                    put("parts", JsonArray(listOf(buildJsonObject { put("text", userText) })))
                })))
                put("safetySettings", JsonArray(SAFETY_CATEGORIES.map { category ->
                    buildJsonObject {
                        put("category", category)
                        put("threshold", ageTier.safetyThreshold)
                    }
                }))
                put("generationConfig", buildJsonObject {
                    put("temperature", JsonPrimitive(if (ageTier == AiAgeTier.KIDS) 0.3 else 0.4))
                    put("maxOutputTokens", JsonPrimitive(effectiveTokens))
                })
            }
            return json.encodeToString(JsonObject.serializer(), payload)
        }

        internal fun parseUpstreamResponse(responseBody: String): Pair<String?, Boolean> {
            return runCatching {
                val root = json.parseToJsonElement(responseBody).jsonObject
                val promptBlock = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
                if (!promptBlock.isNullOrBlank()) {
                    return@runCatching null to true
                }
                val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?: return@runCatching null to false
                val finishReason = candidate["finishReason"]?.jsonPrimitive?.content?.uppercase()
                if (finishReason != null && finishReason in BLOCKED_FINISH_REASONS) {
                    return@runCatching null to true
                }
                val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray
                    ?: return@runCatching null to false
                val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
                    .joinToString("\n")
                    .trim()
                    .takeIf { it.isNotEmpty() }
                text to false
            }.getOrDefault(null to false)
        }

        internal fun parseCandidateText(responseBody: String): String? =
            parseUpstreamResponse(responseBody).first

        private fun defaultCaller(): suspend (AiUpstreamCall) -> AiUpstreamResult = { call ->
            try {
                val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${call.model}:generateContent"
                val response = getOrCreateClient().post(endpoint) {
                    header("x-goog-api-key", call.apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(buildRequestPayload(call.prompt, call.isArabic, call.context, call.maxOutputTokens, call.ageTier))
                }
                if (response.status.value !in 200..299) {
                    AiUpstreamResult.Failure
                } else {
                    val (extracted, blocked) = parseUpstreamResponse(response.bodyAsText())
                    when {
                        blocked -> AiUpstreamResult.SafetyBlocked
                        extracted != null -> AiUpstreamResult.Success(extracted, call.model)
                        else -> AiUpstreamResult.Failure
                    }
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                AiUpstreamResult.Timeout
            } catch (_: io.ktor.client.plugins.HttpRequestTimeoutException) {
                AiUpstreamResult.Timeout
            } catch (_: Exception) {
                AiUpstreamResult.Failure
            }
        }
    }
}
