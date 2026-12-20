package com.rtiqa.backend.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class AiTutorServiceTest {
    private val learner = "00000000-0000-4000-8000-000000000001"
    private val otherLearner = "00000000-0000-4000-8000-000000000002"

    @Test
    fun `disabled service declines generation without upstream work`() = runBlocking<Unit> {
        var called = false
        val service = AiTutorService(
            config = AiTutorConfig(enabled = false, apiKey = "", model = ""),
            upstreamCaller = { _, _, _, _, _ ->
                called = true
                AiUpstreamResult.Success("should not happen", "test-model")
            }
        )
        val response = assertInstanceOf(
            AiTutorOutcome.Disabled::class.java, service.generate(learner, AiGenerateRequest("Explain fractions"))
        )
        assertEquals("AI_TUTOR_DISABLED", response.error.error)
        assertFalse(called)
    }

    @Test
    fun `invalid model name keeps service disabled`() {
        val config = AiTutorConfig(enabled = true, apiKey = "dummy", model = "bad/../model")
        assertFalse(config.isConfigured)
    }

    @Test
    fun `safeguarding guard fails closed before consuming quota or calling upstream`() = runBlocking<Unit> {
        var upstreamCalls = 0
        var access: AiAccessStatus = AiAccessStatus.SAFEGUARDING_DENIED
        val org = "10000000-0000-4000-8000-000000000001"
        val service = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model", dailyLimitPerUser = 1),
            accessGuard = { user, tenant ->
                assertEquals(learner, user)
                assertEquals(org, tenant)
                access
            },
            upstreamCaller = { _, _, _, model, _ ->
                upstreamCalls++
                AiUpstreamResult.Success("ok", model)
            }
        )
        val request = AiGenerateRequest("Explain fractions", isArabic = false)
        val denied = assertInstanceOf(AiTutorOutcome.AccessDenied::class.java, service.generate(learner, request, org))
        assertEquals("AI_SAFEGUARDING_REQUIRED", denied.error.error)

        access = AiAccessStatus.UNAVAILABLE
        val unavailable = assertInstanceOf(AiTutorOutcome.AccessUnavailable::class.java, service.generate(learner, request, org))
        assertEquals("AI_ACCESS_CHECK_FAILED", unavailable.error.error)
        assertEquals(0, upstreamCalls)

        access = AiAccessStatus.ALLOWED
        assertInstanceOf(AiTutorOutcome.Success::class.java, service.generate(learner, request, org))
        assertEquals(1, upstreamCalls)
    }

    @Test
    fun `enabled service returns a verified response and never serializes credentials`() = runBlocking<Unit> {
        val service = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret-key", model = "gemini-test-model", dailyLimitPerUser = 5),
            upstreamCaller = { prompt, isArabic, context, model, apiKey ->
                assertEquals("secret-key", apiKey)
                assertEquals("gemini-test-model", model)
                assertEquals("Lesson 1", context)
                assertTrue(prompt.contains("fractions"))
                assertFalse(isArabic)
                AiUpstreamResult.Success("A fraction represents part of a whole.", model)
            }
        )
        val request = AiGenerateRequest("Explain fractions", isArabic = false, context = "Lesson 1")
        val result = assertInstanceOf(AiTutorOutcome.Success::class.java, service.generate(learner, request))
        val body = Json { encodeDefaults = true }.encodeToString(result.response)
        assertTrue(body.contains(""""isServerProcessed":true"""))
        assertTrue(body.contains(""""model":"gemini-test-model""""))
        assertTrue(body.contains("A fraction represents part of a whole."))
        assertFalse(body.contains("secret-key"))
    }

    @Test
    fun `blank and oversized prompts fail before generation`() = runBlocking<Unit> {
        val service = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model"),
            upstreamCaller = { _, _, _, _, _ -> error("Invalid input reached the provider") }
        )
        for (prompt in listOf("   ", "a".repeat(AiTutorConfig.MAX_PROMPT_LENGTH + 1))) {
            assertInstanceOf(AiTutorOutcome.InvalidRequest::class.java, service.generate(learner, AiGenerateRequest(prompt)))
        }
    }

    @Test
    fun `per-minute burst, user daily quota, and global daily capacity are enforced`() = runBlocking<Unit> {
        var now = Instant.parse("2026-12-19T12:00:00Z")
        val config = AiTutorConfig(
            enabled = true, apiKey = "secret", model = "gemini-test-model",
            dailyLimitPerUser = 3, perMinuteLimitPerUser = 2, globalDailyLimit = 3
        )
        val service = AiTutorService(config, clock = { now },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) })
        suspend fun ask(prompt: String) = service.generate(learner, AiGenerateRequest(prompt))
        assertInstanceOf(AiTutorOutcome.Success::class.java, ask("q1"))
        assertInstanceOf(AiTutorOutcome.Success::class.java, ask("q2"))
        assertEquals("AI_RATE_LIMITED", assertInstanceOf(AiTutorOutcome.RateLimited::class.java, ask("q3")).error.error)

        now = Instant.parse("2026-12-19T12:02:00Z")
        assertInstanceOf(AiTutorOutcome.Success::class.java, ask("q4"))
        assertEquals("AI_QUOTA_EXCEEDED", assertInstanceOf(AiTutorOutcome.RateLimited::class.java, ask("q5")).error.error)
        now = Instant.parse("2026-12-20T00:05:00Z")
        assertInstanceOf(AiTutorOutcome.Success::class.java, ask("q6"))

        val globalService = AiTutorService(config.copy(globalDailyLimit = 1), clock = { now },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) })
        assertInstanceOf(AiTutorOutcome.Success::class.java, globalService.generate(learner, AiGenerateRequest("first")))
        val capped = assertInstanceOf(AiTutorOutcome.RateLimited::class.java,
            globalService.generate(otherLearner, AiGenerateRequest("second")))
        assertEquals("AI_GLOBAL_BUDGET_REACHED", capped.error.error)
    }

    @Test
    fun `safety block, upstream failure, and timeout return safe errors`() = runBlocking<Unit> {
        val config = AiTutorConfig(enabled = true, apiKey = "ultra-secret-token", model = "gemini-test-model")
        suspend fun outcome(upstream: AiUpstreamResult) = AiTutorService(config,
            upstreamCaller = { _, _, _, _, _ -> upstream }).generate(learner, AiGenerateRequest("Explain math"))

        val blocked = assertInstanceOf(AiTutorOutcome.SafetyBlocked::class.java, outcome(AiUpstreamResult.SafetyBlocked))
        assertEquals("AI_SAFETY_BLOCKED", blocked.error.error)
        val failure = assertInstanceOf(AiTutorOutcome.UpstreamError::class.java, outcome(AiUpstreamResult.Failure))
        assertEquals(502, failure.statusCode)
        assertFalse(Json.encodeToString(failure.error).contains("ultra-secret-token"))
        val timeout = assertInstanceOf(AiTutorOutcome.UpstreamError::class.java, outcome(AiUpstreamResult.Timeout))
        assertEquals(504, timeout.statusCode)
        assertEquals("AI_UPSTREAM_TIMEOUT", timeout.error.error)
    }

    @Test
    fun `payload enforces safety settings and parser detects blocked responses and sanitizes control chars`() {
        val payload = AiTutorService.buildRequestPayload("Explain math", isArabic = false, context = null, maxOutputTokens = 512)
        assertTrue(payload.contains(""""safetySettings""""))
        assertTrue(payload.contains(""""BLOCK_LOW_AND_ABOVE""""))
        assertTrue(payload.contains(""""maxOutputTokens":512"""))
        assertEquals("ab", AiTutorService.sanitizeText("a\u0000\u202Eb"))

        val sample = """{"candidates":[{"content":{"parts":[{"text":"Step 1."},{"text":"Step 2."}]}}]}"""
        assertEquals("Step 1.\nStep 2.", AiTutorService.parseCandidateText(sample))
        val blocked = """{"candidates":[{"finishReason":"SAFETY","content":{"parts":[]}}]}"""
        assertEquals(null to true, AiTutorService.parseUpstreamResponse(blocked))
        val promptBlocked = """{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}"""
        assertEquals(null to true, AiTutorService.parseUpstreamResponse(promptBlocked))
        assertEquals(null, AiTutorService.parseCandidateText("not-json"))
    }

    @Test
    fun `guardian minor cannot escalate to adults and receives strict safety settings and token cap`() = runBlocking<Unit> {
        assertEquals(AiAgeTier.TEENS, AiAgeTier.resolve("GUARDIAN", "ADULTS"))
        assertEquals(AiAgeTier.TEENS, AiAgeTier.resolve("GUARDIAN", "UNIVERSITY"))
        assertEquals(AiAgeTier.KIDS, AiAgeTier.resolve("GUARDIAN", "KIDS"))
        assertEquals(AiAgeTier.JUNIORS, AiAgeTier.resolve("GUARDIAN", "JUNIORS"))
        assertEquals(AiAgeTier.ADULTS, AiAgeTier.resolve("ADULT", "ADULTS"))
        assertEquals(AiAgeTier.KIDS, AiAgeTier.resolve("ADULT", "KIDS"))

        var capturedCall: AiUpstreamCall? = null
        val minorService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model", maxOutputTokens = 1000),
            accessGuard = { _, _ -> AiAccessStatus.Allowed("GUARDIAN") },
            tierAwareCaller = { call ->
                capturedCall = call
                AiUpstreamResult.Success("Safe reply for minor.", call.model)
            }
        )
        val request = AiGenerateRequest("Explain gravity", isArabic = false, ageGroup = "ADULTS")
        assertInstanceOf(AiTutorOutcome.Success::class.java, minorService.generate(learner, request))
        assertEquals(AiAgeTier.TEENS, capturedCall?.ageTier)
        assertEquals(AiAgeTier.TEENS.maxTokensCap, capturedCall?.maxOutputTokens)
        val payload = AiTutorService.buildRequestPayload(
            prompt = "Explain gravity",
            isArabic = false,
            context = null,
            maxOutputTokens = 1000,
            ageTier = AiAgeTier.KIDS
        )
        assertTrue(payload.contains(""""BLOCK_LOW_AND_ABOVE""""))
        assertTrue(payload.contains(""""maxOutputTokens":${AiAgeTier.KIDS.maxTokensCap}"""))
        assertTrue(payload.contains(""""temperature":0.3"""))
        assertTrue(payload.contains("child-safe tutor"))

        val adultPayload = AiTutorService.buildRequestPayload(
            prompt = "Explain eigenvalues",
            isArabic = false,
            context = null,
            maxOutputTokens = 1000,
            ageTier = AiAgeTier.ADULTS
        )
        assertTrue(adultPayload.contains(""""BLOCK_MEDIUM_AND_ABOVE""""))
        assertTrue(adultPayload.contains(""""maxOutputTokens":1000"""))
    }

    @Test
    fun `org quota overrides parse safely and enforce per-org daily quota without blocking other orgs`() = runBlocking<Unit> {
        val parsed = AiQuotaPolicy.parseOrgOverrides("org-1:100:10, bad-entry, org-2:0:5, org-3:250, org-4:notanumber")
        assertEquals(2, parsed.size)
        assertEquals(AiOrgQuotaOverride(dailyLimit = 100, perMinuteUserLimit = 10), parsed["org-1"])
        assertEquals(AiOrgQuotaOverride(dailyLimit = 250, perMinuteUserLimit = null), parsed["org-3"])

        val orgA = "10000000-0000-4000-8000-00000000000a"
        val orgB = "20000000-0000-4000-8000-00000000000b"
        val service = AiTutorService(
            config = AiTutorConfig(
                enabled = true,
                apiKey = "secret",
                model = "gemini-test-model",
                dailyLimitPerUser = 10,
                perMinuteLimitPerUser = 10,
                orgDailyLimit = 5,
                globalDailyLimit = 100,
                orgQuotaOverrides = mapOf(orgA to AiOrgQuotaOverride(dailyLimit = 1, perMinuteUserLimit = 5))
            ),
            clock = { Instant.parse("2026-12-20T09:00:00Z") },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        val first = assertInstanceOf(AiTutorOutcome.Success::class.java,
            service.generate(learner, AiGenerateRequest("q1", isArabic = false), orgA))
        assertEquals(9, first.rateLimit?.remainingUserDaily)
        assertTrue(checkNotNull(first.rateLimit).resetEpochSeconds > 0)
        val capped = assertInstanceOf(AiTutorOutcome.RateLimited::class.java,
            service.generate(learner, AiGenerateRequest("q2", isArabic = false), orgA))
        assertEquals("AI_ORG_QUOTA_EXCEEDED", capped.error.error)
        assertEquals(9, capped.rateLimit?.remainingUserDaily)
        assertEquals(first.rateLimit?.resetEpochSeconds, capped.rateLimit?.resetEpochSeconds)
        assertInstanceOf(AiTutorOutcome.Success::class.java,
            service.generate(learner, AiGenerateRequest("q3", isArabic = false), orgB))
    }

    @Test
    fun `global per-minute capacity rejects another learner and reports reset time`() = runBlocking<Unit> {
        val now = Instant.parse("2026-12-20T10:00:00Z")
        val service = AiTutorService(
            config = AiTutorConfig(
                enabled = true, apiKey = "secret", model = "gemini-test-model", dailyLimitPerUser = 10,
                perMinuteLimitPerUser = 10, globalDailyLimit = 100, globalPerMinuteLimit = 1
            ),
            clock = { now },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        assertInstanceOf(AiTutorOutcome.Success::class.java, service.generate(learner, AiGenerateRequest("first")))
        val capped = assertInstanceOf(AiTutorOutcome.RateLimited::class.java,
            service.generate(otherLearner, AiGenerateRequest("second")))
        assertEquals("AI_GLOBAL_BUDGET_REACHED", capped.error.error)
        assertTrue(checkNotNull(capped.rateLimit).resetEpochSeconds > now.epochSecond)
    }

}
