package com.rtiqa.backend.ai

import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class AiTutorRoutesTest {

    private fun testApp(
        service: AiTutorService,
        subject: String = "00000000-0000-4000-8000-000000000001",
        block: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit
    ) = testApplication {
        application {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
            }
            install(Authentication) {
                provider("auth-jwt") {
                    authenticate { ctx -> ctx.principal(UserIdPrincipal(subject)) }
                }
            }
            // Legacy service contract fixture only. The production userSyncRoutes now
            // mounts SchoolTutor; its authentication, consent and route contract are
            // independently exercised by backend.tutor.TutorRoutesTest.
            // Never mount this general-generation endpoint in Application.module.
            routing {
                authenticate("auth-jwt") {
                    post("/__test/legacy-ai/generate") {
                        val user = call.principal<UserIdPrincipal>()!!.name
                        val request = call.receive<AiGenerateRequest>()
                        val result = service.generate(user, request, call.request.header("X-Organization-Id"))
                        call.response.headers.append("Cache-Control", "no-store")
                        val quota = when (result) {
                            is AiTutorOutcome.Success -> result.rateLimit
                            is AiTutorOutcome.RateLimited -> result.rateLimit
                            else -> null
                        }
                        quota?.let {
                            call.response.headers.append("X-RateLimit-Remaining-User-Daily", it.remainingUserDaily.toString())
                            call.response.headers.append("X-RateLimit-Reset-Utc", it.resetEpochSeconds.toString())
                        }
                        when (result) {
                            is AiTutorOutcome.Success -> call.respond(HttpStatusCode.OK, result.response)
                            is AiTutorOutcome.Disabled -> call.respond(HttpStatusCode.Forbidden, result.error)
                            is AiTutorOutcome.AccessDenied -> call.respond(HttpStatusCode.Forbidden, result.error)
                            is AiTutorOutcome.AccessUnavailable -> call.respond(HttpStatusCode.ServiceUnavailable, result.error)
                            is AiTutorOutcome.InvalidRequest -> call.respond(HttpStatusCode.BadRequest, result.error)
                            is AiTutorOutcome.RateLimited -> call.respond(HttpStatusCode.TooManyRequests, result.error)
                            is AiTutorOutcome.SafetyBlocked -> call.respond(HttpStatusCode.UnprocessableEntity, result.error)
                            is AiTutorOutcome.UpstreamError -> call.respond(HttpStatusCode.fromValue(result.statusCode), result.error)
                        }
                    }
                }
            }
        }
        block()
    }

    @Test
    fun `disabled by default returns 403 without calling upstream`() {
        var called = false
        val service = AiTutorService(
            config = AiTutorConfig(enabled = false, apiKey = "", model = ""),
            upstreamCaller = { _, _, _, _, _ ->
                called = true
                AiUpstreamResult.Success("should not happen", "test-model")
            }
        )
        testApp(service) {
            val response = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Explain fractions","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.Forbidden, response.status)
            assertTrue(response.bodyAsText().contains("AI_TUTOR_DISABLED"))
            assertFalse(called)
        }
    }

    @Test
    fun `invalid model name keeps service disabled`() {
        val config = AiTutorConfig(enabled = true, apiKey = "dummy", model = "bad/../model")
        assertFalse(config.isConfigured)
    }

    @Test
    fun `safeguarding guard fails closed before consuming quota or calling upstream`() {
        var upstreamCalls = 0
        val deniedService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model", dailyLimitPerUser = 1),
            accessGuard = { _, _ -> AiAccessStatus.SAFEGUARDING_DENIED },
            upstreamCaller = { _, _, _, model, _ ->
                upstreamCalls++
                AiUpstreamResult.Success("ok", model)
            }
        )
        testApp(deniedService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                header("X-Organization-Id", "10000000-0000-4000-8000-000000000001")
                setBody("""{"prompt":"Explain fractions","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.Forbidden, res.status)
            assertTrue(res.bodyAsText().contains("AI_SAFEGUARDING_REQUIRED"))
            assertEquals(0, upstreamCalls)
        }

        val unavailableService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model"),
            accessGuard = { _, _ -> AiAccessStatus.UNAVAILABLE },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        testApp(unavailableService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Explain fractions","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, res.status)
            assertTrue(res.bodyAsText().contains("AI_ACCESS_CHECK_FAILED"))
        }
    }

    @Test
    fun `enabled service returns verified server response matching Android DTO`() {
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
        testApp(service) {
            val response = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Explain fractions","isArabic":false,"context":"Lesson 1"}""")
            }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("no-store", response.headers["Cache-Control"])
            val body = response.bodyAsText()
            assertTrue(body.contains(""""isServerProcessed":true"""))
            assertTrue(body.contains(""""model":"gemini-test-model""""))
            assertTrue(body.contains("A fraction represents part of a whole."))
            assertFalse(body.contains("secret-key"))
        }
    }

    @Test
    fun `blank and oversized prompts return 400`() {
        val service = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "secret", model = "gemini-test-model"),
            upstreamCaller = { _, _, _, _, _ -> AiUpstreamResult.Success("ok", "gemini-test-model") }
        )
        testApp(service) {
            val blank = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"   ","isArabic":true}""")
            }
            assertEquals(HttpStatusCode.BadRequest, blank.status)

            val longPrompt = "a".repeat(AiTutorConfig.MAX_PROMPT_LENGTH + 1)
            val oversized = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"$longPrompt","isArabic":true}""")
            }
            assertEquals(HttpStatusCode.BadRequest, oversized.status)
        }
    }

    @Test
    fun `per-minute burst, user daily quota, and global budget cap enforce 429`() {
        var now = Instant.parse("2026-12-19T12:00:00Z")
        val service = AiTutorService(
            config = AiTutorConfig(
                enabled = true,
                apiKey = "secret",
                model = "gemini-test-model",
                dailyLimitPerUser = 3,
                perMinuteLimitPerUser = 2,
                globalDailyLimit = 3
            ),
            clock = { now },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        testApp(service) {
            assertEquals(HttpStatusCode.OK, client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q1"}""") }.status)
            assertEquals(HttpStatusCode.OK, client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q2"}""") }.status)
            val burst = client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q3"}""") }
            assertEquals(HttpStatusCode.TooManyRequests, burst.status)
            assertTrue(burst.bodyAsText().contains("AI_RATE_LIMITED"))

            now = Instant.parse("2026-12-19T12:02:00Z")
            assertEquals(HttpStatusCode.OK, client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q4"}""") }.status)
            val daily = client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q5"}""") }
            assertEquals(HttpStatusCode.TooManyRequests, daily.status)
            assertTrue(daily.bodyAsText().contains("AI_QUOTA_EXCEEDED"))

            now = Instant.parse("2026-12-20T00:05:00Z")
            assertEquals(HttpStatusCode.OK, client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"q6"}""") }.status)
        }

        // Global daily budget cap stops a second user once the shared daily ceiling is hit.
        var gNow = Instant.parse("2026-12-19T12:00:00Z")
        val globalCapService = AiTutorService(
            config = AiTutorConfig(
                enabled = true,
                apiKey = "secret",
                model = "gemini-test-model",
                dailyLimitPerUser = 10,
                perMinuteLimitPerUser = 10,
                globalDailyLimit = 1
            ),
            clock = { gNow },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        testApp(globalCapService, subject = "00000000-0000-4000-8000-000000000001") {
            assertEquals(HttpStatusCode.OK, client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"first"}""") }.status)
        }
        testApp(globalCapService, subject = "00000000-0000-4000-8000-000000000002") {
            val capped = client.post("/__test/legacy-ai/generate") { contentType(ContentType.Application.Json); setBody("""{"prompt":"second"}""") }
            assertEquals(HttpStatusCode.TooManyRequests, capped.status)
            assertTrue(capped.bodyAsText().contains("AI_GLOBAL_BUDGET_REACHED"))
        }
    }

    @Test
    fun `safety block, upstream failure, and timeout map cleanly without leaking secrets`() {
        val safetyService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "ultra-secret-token", model = "gemini-test-model"),
            upstreamCaller = { _, _, _, _, _ -> AiUpstreamResult.SafetyBlocked }
        )
        testApp(safetyService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"blocked"}""")
            }
            assertEquals(HttpStatusCode.UnprocessableEntity, res.status)
            assertTrue(res.bodyAsText().contains("AI_SAFETY_BLOCKED"))
        }

        val failingService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "ultra-secret-token", model = "gemini-test-model"),
            upstreamCaller = { _, _, _, _, _ -> AiUpstreamResult.Failure }
        )
        testApp(failingService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"hello"}""")
            }
            assertEquals(HttpStatusCode.BadGateway, res.status)
            assertFalse(res.bodyAsText().contains("ultra-secret-token"))
        }

        val timeoutService = AiTutorService(
            config = AiTutorConfig(enabled = true, apiKey = "ultra-secret-token", model = "gemini-test-model"),
            upstreamCaller = { _, _, _, _, _ -> AiUpstreamResult.Timeout }
        )
        testApp(timeoutService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"hello"}""")
            }
            assertEquals(HttpStatusCode.GatewayTimeout, res.status)
            assertTrue(res.bodyAsText().contains("AI_UPSTREAM_TIMEOUT"))
        }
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
    fun `guardian minor cannot escalate to adults and receives strict safety settings and token cap`() {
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
        testApp(minorService) {
            val res = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Explain gravity","isArabic":false,"ageGroup":"ADULTS"}""")
            }
            assertEquals(HttpStatusCode.OK, res.status)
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
        }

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
    fun `org quota overrides parse safely and enforce per-org daily quota without blocking other orgs`() {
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
        testApp(service, subject = "00000000-0000-4000-8000-000000000001") {
            val first = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                header("X-Organization-Id", orgA)
                setBody("""{"prompt":"q1","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.OK, first.status)
            assertEquals("9", first.headers["X-RateLimit-Remaining-User-Daily"])
            assertTrue(!first.headers["X-RateLimit-Reset-Utc"].isNullOrBlank())

            val orgCapped = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                header("X-Organization-Id", orgA)
                setBody("""{"prompt":"q2","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.TooManyRequests, orgCapped.status)
            assertTrue(orgCapped.bodyAsText().contains("AI_ORG_QUOTA_EXCEEDED"))
            assertEquals("9", orgCapped.headers["X-RateLimit-Remaining-User-Daily"])
            assertTrue(!orgCapped.headers["X-RateLimit-Reset-Utc"].isNullOrBlank())

            val otherOrg = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                header("X-Organization-Id", orgB)
                setBody("""{"prompt":"q3","isArabic":false}""")
            }
            assertEquals(HttpStatusCode.OK, otherOrg.status)
        }
    }

    @Test
    fun `global per-minute capacity limit returns 429 AI_GLOBAL_BUDGET_REACHED`() {
        var now = Instant.parse("2026-12-20T10:00:00Z")
        val service = AiTutorService(
            config = AiTutorConfig(
                enabled = true,
                apiKey = "secret",
                model = "gemini-test-model",
                dailyLimitPerUser = 10,
                perMinuteLimitPerUser = 10,
                globalDailyLimit = 100,
                globalPerMinuteLimit = 1
            ),
            clock = { now },
            upstreamCaller = { _, _, _, model, _ -> AiUpstreamResult.Success("ok", model) }
        )
        testApp(service, subject = "00000000-0000-4000-8000-000000000001") {
            assertEquals(
                HttpStatusCode.OK,
                client.post("/__test/legacy-ai/generate") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"prompt":"first"}""")
                }.status
            )
        }
        testApp(service, subject = "00000000-0000-4000-8000-000000000002") {
            val capped = client.post("/__test/legacy-ai/generate") {
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"second"}""")
            }
            assertEquals(HttpStatusCode.TooManyRequests, capped.status)
            assertTrue(capped.bodyAsText().contains("AI_GLOBAL_BUDGET_REACHED"))
            assertTrue(!capped.headers["X-RateLimit-Reset-Utc"].isNullOrBlank())
        }
    }
}
