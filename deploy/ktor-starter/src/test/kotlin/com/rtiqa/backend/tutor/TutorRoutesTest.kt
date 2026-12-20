package com.rtiqa.backend.tutor

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.rtiqa.backend.sync.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import javax.imageio.ImageIO

class TutorRoutesTest {
    private val user = UUID.randomUUID()
    private val session = UUID.randomUUID()
    private val tenant = UUID.randomUUID()
    private val lessonId = UUID.randomUUID()
    private val path = "/api/v1/ai/generate"
    private val input = """{"prompt":"Explain fractions","shareWithTutor":true,"isArabic":false}"""
    private var allowed = true
    private var budget = true
    private var revokedDuringCall = false
    private var reservations = 0
    private var calls = 0
    private var seen = ""
    private var fail = false

    private val access = object : TutorAccess {
        override suspend fun available(owner: TutorOwner): Boolean =
            owner == TutorOwner(user, tenant, session) && allowed

        override suspend fun reserve(owner: TutorOwner, question: AiGenerateRequest): TutorLesson? {
            if (!budget) reject(HttpStatusCode.TooManyRequests)
            if (question.lessonId != null && question.lessonId != lessonId.toString()) reject(HttpStatusCode.Forbidden)
            reservations++
            return question.lessonId?.let { TutorLesson("Pie", "Cut a pie in half.", "BEGINNER", "ALL") }
        }
    }

    private fun Application.moduleForTest(
        school: Boolean = false, enabled: Boolean = true, withSession: Boolean = true
    ) {
        install(ContentNegotiation) { json() }
        install(Authentication) {
            provider("auth-jwt") {
                authenticate { ctx ->
                    val claims = JWT.create().withSubject(user.toString())
                    if (withSession) claims.withClaim("session_id", session.toString())
                    val grant = claims.sign(Algorithm.HMAC256(UUID.randomUUID().toString()))
                    ctx.principal(JWTPrincipal(JWT.decode(grant)))
                }
            }
        }
        val fake = TutorProvider { q, lesson ->
            calls++
            if (fail) error("internal diagnostic must not escape")
            if (revokedDuringCall) allowed = false
            seen = vertexPayload(q, lesson).toString()
            AiGenerateResponse("Half is 1/2", "gemini-test", true)
        }
        val service = if (enabled) TutorService(if (school) SchoolTutor else fake, access) else null
        routing { userSyncRoutes(tutor = service) }
    }

    private suspend fun ApplicationTestBuilder.ask(body: String = input, org: String = tenant.toString()) =
        client.post(path) {
            header("X-Tenant-Id", org)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    @Test fun publicDailyPacketNeedsNoIdentityAndDoesNotStartGeneration() = testApplication {
        application { moduleForTest(school = true) }
        val response = client.get("/api/v1/ai/daily")
        assertEquals(200, response.status.value)
        val exercises = Json.decodeFromString<Map<String, AiGenerateResponse>>(response.bodyAsText())
        assertEquals(6, exercises.size)
        for (level in listOf("PRIMARY", "STANDARD", "ADVANCED")) {
            val ar = exercises.getValue("ar_$level")
            val en = exercises.getValue("en_$level")
            assertNotEquals(ar.text, en.text)
            assertTrue(ar.expected!!.toInt() > 0)
            assertEquals(ar.expected, en.expected)
            assertEquals("rtiqa-daily-v1", en.model)
            assertFalse(en.hint.isNullOrBlank())
        }
        assertEquals(400, client.get("/api/v1/ai/daily?level=PRIMARY").status.value)
        assertEquals(0, calls + reservations)
    }

    @Test fun schoolDeploymentOnlyAcceptsFixedReviewWithoutChatOrAttachments() = testApplication {
        application { moduleForTest(school = true) }
        assertSame(SchoolTutor, schoolTutor().provider)
        assertSame(SchoolAccess, schoolTutor().access)
        val payload = """{"prompt":"LESSON_REVIEW_V1","lessonId":"$lessonId","shareWithTutor":true,"isArabic":false}"""
        val status = client.get("/api/v1/ai/availability") { header("X-Tenant-Id", tenant.toString()) }
        assertTrue(Json.parseToJsonElement(status.bodyAsText()).jsonObject.getValue("schoolReview").jsonPrimitive.boolean)
        for (body in listOf(input, payload.replace("LESSON_REVIEW_V1","Explain something"),
            payload.replaceFirst("{", """{"imageJpeg":"abc","""),
            payload.replaceFirst("{", """{"history":[{"question":"why","answer":"yes"}],"""))) {
            assertEquals(400, ask(body).status.value)
        }
        assertEquals(0, reservations)
        val result = ask(payload)
        assertEquals(200, result.status.value)
        assertEquals("no-store", result.headers[HttpHeaders.CacheControl])
        val exercise = Json.decodeFromString<AiGenerateResponse>(result.bodyAsText())
        assertEquals("rtiqa-lesson-v1", exercise.model)
        assertEquals("half", exercise.expected)
        assertTrue("____" in exercise.text && "half" !in exercise.text)
        assertEquals(1, reservations)
        assertEquals(0, calls)
    }

    @Test fun preflightAndLessonConversation() = testApplication {
        application { moduleForTest() }
        val status = client.get("/api/v1/ai/availability") { header("X-Tenant-Id", tenant.toString()) }
        assertEquals(HttpStatusCode.OK, status.status)
        assertEquals(0, reservations)
        val result = ask("""{"prompt":"What next?","shareWithTutor":true,"lessonId":"$lessonId",
            "history":[{"question":"Why?","answer":"One whole"}],"level":"PRIMARY"}""")
        assertEquals(HttpStatusCode.OK, result.status)
        assertEquals("no-store", result.headers["Cache-Control"])
        assertTrue(result.bodyAsText().contains("Half is 1/2"))
        assertTrue("Cut a pie" in seen && "One whole" in seen && "Arabic" in seen)
        assertFalse(listOf(user, tenant, session, lessonId).any { it.toString() in seen })
        assertEquals(1, calls)
    }

    @Test fun deniesWrongOrganizationLessonAndRevokedPermission() = testApplication {
        application { moduleForTest() }
        assertEquals(403, ask(org = UUID.randomUUID().toString()).status.value)
        assertEquals(400, ask(org = "invalid").status.value)
        assertEquals(403, ask("""{"prompt":"Hi","shareWithTutor":true,"lessonId":"${UUID.randomUUID()}"}""").status.value)
        allowed = false
        assertEquals(403, ask().status.value)
        assertEquals(0, calls)
        assertEquals(0, reservations)
    }

    @Test fun disabledTutorNeverReservesOrCallsProvider() = testApplication {
        application { moduleForTest(enabled = false) }
        val denied = ask()
        assertEquals(HttpStatusCode.Forbidden, denied.status)
        assertEquals("no-store", denied.headers[HttpHeaders.CacheControl])
        assertEquals(0, reservations + calls)
    }

    @Test fun sessionClaimIsRequiredForRealTutorRoutes() = testApplication {
        application { moduleForTest(withSession = false) }
        assertEquals(HttpStatusCode.Unauthorized, ask().status)
        val availability = client.get("/api/v1/ai/availability") { header("X-Tenant-Id", tenant.toString()) }
        assertEquals(HttpStatusCode.Unauthorized, availability.status)
        assertEquals(0, reservations + calls)
    }

    @Test fun invalidPrivateAndOversizedInputsNeverReachProvider() = testApplication {
        application { moduleForTest() }
        assertEquals(403, ask("""{"prompt":"Hi"}""").status.value)
        assertEquals(400, ask("{").status.value)
        assertEquals(400, ask(input.replace("Explain fractions", " ")).status.value)
        assertEquals(400, ask(input.replace("Explain fractions", "x".repeat(1001))).status.value)
        assertEquals(400, ask(input.replace("{", """{"role":"ADULT",""")).status.value)
        assertEquals(400, ask(input.replace("{", """{"imageJpeg":"no image",""")).status.value)
        assertEquals(422, ask(input.replace("Explain fractions", "Email me at student@example.org")).status.value)
        assertEquals(413, ask("x".repeat(400001)).status.value)
        assertEquals(0, reservations)
        assertEquals(0, calls)
    }

    @Test fun noRetryOrLeakOnQuotaProviderErrorsAndMidFlightRevocation() = testApplication {
        application { moduleForTest() }
        budget = false
        val capped = ask()
        assertEquals(429, capped.status.value)
        assertEquals("no-store", capped.headers[HttpHeaders.CacheControl])
        assertEquals(0, calls)
        budget = true
        fail = true
        val failure = ask()
        assertEquals(503, failure.status.value)
        assertFalse("diagnostic" in failure.bodyAsText())
        fail = false
        revokedDuringCall = true
        assertEquals(403, ask().status.value)
        assertEquals(2, calls)
    }

    @Test fun providerEndpointIsServerConfiguredAndCannotBeRedirected() {
        val env = mapOf("RTIQA_TUTOR_PROJECT" to "sample-project", "RTIQA_TUTOR_LOCATION" to "asia-south1",
            "RTIQA_TUTOR_MODEL" to "gemini-test")
        assertTrue(vertexEndpoint(env)!!.startsWith("https://asia-south1-aiplatform.googleapis.com/v1/"))
        assertNull(vertexEndpoint(emptyMap()))
        assertNull(vertexEndpoint(env + ("RTIQA_TUTOR_MODEL" to "gemini-../other")))
        assertNull(vertexEndpoint(env + ("RTIQA_TUTOR_LOCATION" to "example.net")))
    }

    @Test fun responseRejectsBlockedIncompleteAndSensitiveOutputAndHidesThoughts() {
        val data = """{"modelVersion":"gemini-test","candidates":[{"finishReason":"STOP",
          "content":{"parts":[{"thought":true,"text":"private"},{"text":"First "},{"text":"step"}]}}]}"""
        fun decode(raw: String) = vertexAnswer(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("First step", decode(data).text)
        for (reason in listOf("SAFETY","MAX_TOKENS","RECITATION","SPII","OTHER")) {
            assertThrows(TutorFailure::class.java) { decode(data.replace("STOP", reason)) }
        }
        assertThrows(TutorFailure::class.java) { decode(data.replace("First ", "a@example.com ")) }
        assertThrows(TutorFailure::class.java) { decode("""{"promptFeedback":{"blockReason":"SAFETY"}}""") }
    }

    @Test fun jpegIsBoundedAndReencodedBeforeSending() {
        fun sample(size: Int): String {
            val stream = ByteArrayOutputStream()
            ImageIO.write(BufferedImage(size, 16, BufferedImage.TYPE_INT_RGB), "jpg", stream)
            stream.write("unrelated suffix".toByteArray())
            return Base64.getEncoder().encodeToString(stream.toByteArray())
        }
        val clean = sanitizedImage(sample(16))
        assertFalse(Base64.getDecoder().decode(clean).decodeToString().contains("unrelated suffix"))
        val prompt = vertexPayload(AiGenerateRequest("Solve", imageJpeg = clean, shareWithTutor = true), null)
        assertTrue("image/jpeg" in prompt.toString())
        assertThrows(TutorFailure::class.java) { sanitizedImage(sample(1281)) }
    }
}
