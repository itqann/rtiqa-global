package com.rtiqa.mobile.ui.tutor

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.rtiqa.core.ai.StudyLesson
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.NetworkAiGenerateRequest
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.api.TutorSession
import com.rtiqa.core.network.session.RestSessionStoreImpl
import com.rtiqa.core.security.SecurityManager
import com.rtiqa.mobile.data.repository.AiRepository
import com.rtiqa.mobile.data.repository.ExerciseRequest
import com.rtiqa.mobile.data.repository.TutorIssue
import com.rtiqa.mobile.data.repository.TutorOwner
import com.rtiqa.mobile.ui.screens.AiTutorScreen
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.TutorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class TutorRepositoryAndReviewTest {
    @get:Rule val compose = createComposeRule()
    private val owner = TutorOwner(
        "00000000-0000-4000-8000-000000000001",
        "00000000-0000-4000-8000-000000000002",
        "00000000-0000-4000-8000-000000000003"
    )
    private val lesson = StudyLesson("00000000-0000-4000-8000-000000000004", "Fractions", "Divide a whole into equal parts.")

    @Test fun repositoryChecksSchoolAuthorizationAndMapsWireFailures() = runBlocking<Unit> {
        val gateway = Gateway()
        val repository = repository(gateway)
        val request = ExerciseRequest(owner, arabic = false, StudyLevel.PRIMARY, lesson.id)

        val reply = repository.exercise(request)
        assertTrue(reply.cloud)
        assertNull(reply.issue)
        assertEquals("What fraction is ___?", reply.reply?.text)
        assertEquals("half", reply.reply?.practice?.expected)
        assertEquals(owner.session, gateway.tag?.id)
        assertEquals(owner.org, gateway.tag?.org)
        assertEquals(NetworkAiGenerateRequest(
            "LESSON_REVIEW_V1", isArabic = false, level = "PRIMARY", lessonId = lesson.id, shareWithTutor = true
        ), gateway.request)
        assertFalse(gateway.body.contains(lesson.content))

        for ((status, expected) in mapOf(
            400 to TutorIssue.INVALID, 401 to TutorIssue.SIGN_IN, 403 to TutorIssue.UNAVAILABLE,
            413 to TutorIssue.INVALID, 415 to TutorIssue.INVALID, 422 to TutorIssue.BLOCKED,
            429 to TutorIssue.LIMIT, 503 to TutorIssue.UNAVAILABLE
        )) {
            gateway.status = status
            val failure = repository.exercise(request)
            assertEquals(expected, failure.issue)
            assertNull(failure.reply)
            assertFalse(failure.cloud)
        }
        gateway.status = 200
        gateway.verified = false
        assertEquals(TutorIssue.UNAVAILABLE, repository.exercise(request).issue)
        gateway.verified = true
        gateway.schoolReview = false
        val submissions = gateway.submissions
        assertEquals(TutorIssue.UNAVAILABLE, repository.exercise(request).issue)
        assertEquals(submissions, gateway.submissions)
        gateway.schoolReview = true
        gateway.offline = true
        assertEquals(TutorIssue.OFFLINE, repository.exercise(request).issue)
    }

    @Test fun schoolQuotaIsShownAndFreeFormStudyStaysOnDevice() {
        val gateway = Gateway().apply { status = 429 }
        val vm = AiTutorViewModel(Dispatchers.Main.immediate)
        val repo = repository(gateway)
        compose.setContent {
            MaterialTheme { AiTutorScreen(vm.state.collectAsState().value, vm, ar = false, online = true) }
        }
        compose.runOnIdle { vm.bind(repo, owner) }
        waitForState(vm) { !it.busy && it.owner == owner }
        compose.runOnIdle { vm.selectLesson(lesson) }
        waitForState(vm) { !it.busy && it.lesson == lesson }

        compose.onNodeWithTag("ai_send_button").assertIsNotEnabled()
        compose.onNodeWithTag("tutor_server").performScrollTo().performClick()
        compose.onNodeWithText("Get exercise").performClick()
        waitForState(vm) { it.issue == TutorIssue.LIMIT && !it.busy }
        compose.onNodeWithTag("ai_error_message").assertTextEquals("You reached your usage limit. Take a break.")
        assertTrue(vm.state.value.turns.isEmpty())
        assertEquals("LESSON_REVIEW_V1", gateway.request?.prompt)

        val prompt = "What is 2+2?"
        compose.onNodeWithTag("ai_chat_input").performTextInput(prompt)
        compose.onNodeWithTag("ai_send_button").assertIsEnabled().performClick()
        waitForState(vm) { !it.busy && it.turns.isNotEmpty() }
        val turn = vm.state.value.turns.single()
        assertEquals(prompt, turn.question)
        assertFalse(turn.cloud)
        assertTrue(turn.answer.isNotBlank())
        assertEquals(1, gateway.submissions)
        assertFalse(gateway.body.contains(prompt))
    }

    private fun waitForState(vm: AiTutorViewModel, predicate: (TutorState) -> Boolean) =
        compose.waitUntil(5_000) {
            ShadowLooper.idleMainLooper()
            predicate(vm.state.value)
        }

    private fun repository(gateway: Gateway): AiRepository {
        val encrypted = MemorySecurity()
        val sessions = RestSessionStoreImpl(encrypted)
        val uid = checkNotNull(owner.user)
        val sid = checkNotNull(owner.session)
        val expiry = System.currentTimeMillis() / 1000 + 3_600
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"$uid","session_id":"$sid","exp":$expiry}""".toByteArray())
        sessions.install("fixture.$payload.signature", "refresh", uid, owner.org, sid)
        val client = OkHttpClient.Builder().addInterceptor(gateway).build()
        val api = Retrofit.Builder().baseUrl("https://example.invalid/").client(client)
            .addConverterFactory(MoshiConverterFactory.create(RetrofitNetworkClient.createMoshi()))
            .build().create(RtiqaApiService::class.java)
        return AiRepository(sessions, encrypted, { api })
    }

    private class Gateway : Interceptor {
        @Volatile var status = 200
        @Volatile var schoolReview = true
        @Volatile var verified = true
        @Volatile var offline = false
        @Volatile var submissions = 0
        @Volatile var body = ""
        @Volatile var tag: TutorSession? = null
        @Volatile var request: NetworkAiGenerateRequest? = null
        private val adapter = RetrofitNetworkClient.createMoshi().adapter(NetworkAiGenerateRequest::class.java)

        override fun intercept(chain: Interceptor.Chain): Response {
            if (offline) throw IOException("Fixture is offline")
            val http = chain.request()
            val (code, payload) = when (http.url.encodedPath) {
                "/api/v1/ai/availability" -> 200 to """{"available":true,"schoolReview":$schoolReview}"""
                "/api/v1/ai/generate" -> {
                    submissions++
                    tag = http.tag(TutorSession::class.java)
                    val buffer = Buffer()
                    checkNotNull(http.body).writeTo(buffer)
                    body = buffer.readUtf8()
                    request = adapter.fromJson(body)
                    status to if (status == 200) """{"text":"What fraction is ___?","model":"rtiqa-lesson-v1","isServerProcessed":$verified,"expected":"half","hint":"Two equal pieces"}"""
                    else "{}"
                }
                else -> error("Unexpected tutor route")
            }
            return Response.Builder().request(http).protocol(Protocol.HTTP_1_1).code(code).message("Tutor fixture")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }
    }

    private class MemorySecurity : SecurityManager {
        private val entries = ConcurrentHashMap<String, String>()
        override fun putEncryptedString(key: String, value: String) { entries[key] = value }
        override fun getEncryptedString(key: String, defaultValue: String?): String? = entries[key] ?: defaultValue
        override fun removeKey(key: String) { entries.remove(key) }
        override fun clearAll() { entries.clear() }
    }
}
