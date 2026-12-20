package com.rtiqa.mobile.ui.tournaments

import android.os.SystemClock
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.SavedStateHandle
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.LogicCupApi
import com.rtiqa.core.network.api.NetworkLogicCup
import com.rtiqa.core.network.api.NetworkLogicCupStanding
import com.rtiqa.core.network.api.NetworkTournamentQuestionDto
import com.rtiqa.mobile.domain.model.UserProfile
import com.rtiqa.mobile.ui.screens.HomeScreen
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class LogicCupJourneyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun arabicJourneyRecoversWhenSubmissionReceiptIsLost() = journey(isArabic = true, dropReceipt = true)

    @Test fun englishJourneyShowsScoreMedalAndGlobalStandingAfterClose() = journey(isArabic = false, dropReceipt = false)

    private fun journey(isArabic: Boolean, dropReceipt: Boolean) {
        val gateway = CupGateway(dropReceipt)
        val api = Retrofit.Builder().baseUrl("https://example.invalid/")
            .client(OkHttpClient.Builder().addInterceptor(gateway).build())
            .addConverterFactory(MoshiConverterFactory.create(RetrofitNetworkClient.createMoshi()))
            .build().create(LogicCupApi::class.java)
        val vm = TournamentsViewModel(SavedStateHandle(), api, SystemClock::elapsedRealtime)
        compose.setContent {
            var route by remember { mutableStateOf("home") }
            CompositionLocalProvider(LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme {
                    if (route == "home") {
                        HomeScreen(UserProfile(), emptyList(), onCourseClick = {}, onNavigate = { route = it },
                            onToggleBookmark = { _, _ -> }, onToggleDownload = { _, _ -> }, onToggleLanguage = {},
                            isArabic = isArabic)
                    } else if (route == "tournaments_hub") {
                        TournamentsHubScreen(vm, "test-session", isArabic, onBack = { route = "home" }, onSignIn = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("student_dashboard_screen")
            .performScrollToNode(hasTestTag("tournaments_hub_banner_card"))
        compose.onNodeWithText(if (isArabic) "تنافس الآن" else "Compete now").performClick()
        tap("logic_cup_register")
        tap("logic_cup_start")
        tap("logic_cup_confirm_start")
        tap("logic_cup_option_2")
        tap("logic_cup_submit")
        tap("logic_cup_confirm_submit")
        if (dropReceipt) {
            val retry = if (isArabic) "إعادة الإرسال" else "Retry submission"
            compose.waitUntil(5_000) { compose.onAllNodesWithText(retry).fetchSemanticsNodes().isNotEmpty() }
            tap("logic_cup_submit")
        }
        val receipt = if (isArabic) "تم تسليم الإجابات" else "Answers submitted"
        compose.waitUntil(5_000) { compose.onAllNodesWithText(receipt).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("logic_cup_score").assertDoesNotExist()
        gateway.closed = true
        tap("logic_cup_refresh")
        awaitTag("logic_cup_score")
        compose.onNodeWithTag("logic_cup_score").assertTextEquals(if (isArabic) "النتيجة 10 نقطة" else "Score 10 points")
        compose.onNodeWithTag("logic_cup_medal").assertTextContains(if (isArabic) "ذهبية" else "Gold medal", substring = true)
        compose.onNodeWithContentDescription(if (isArabic) "رجوع" else "Back").performClick()
        tap("logic_cup_leaderboard")
        compose.onNodeWithText(if (isArabic) "المركز 1 · أنت" else "Rank 1 · You").assertExists()
        assertEquals(if (dropReceipt) 2 else 1, gateway.submissions)
        assertEquals("""{"question-a":2}""", gateway.lastAnswers)
    }

    private fun awaitTag(tag: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(tag: String) {
        awaitTag(tag)
        val node = compose.onNodeWithTag(tag)
        if (tag != "logic_cup_confirm_start" && tag != "logic_cup_confirm_submit") node.performScrollTo()
        node.performClick()
    }

    private class CupGateway(private val dropReceipt: Boolean) : Interceptor {
        private var participantStatus: String? = null
        @Volatile var closed = false
        @Volatile var submissions = 0
        @Volatile var lastAnswers = ""
        private val adapter = RetrofitNetworkClient.createMoshi().adapter(NetworkLogicCup::class.java)
        private val mediaType = "application/json".toMediaType()
        private val question = NetworkTournamentQuestionDto(
            "question-a", "cup-a", 1, "ما العدد التالي؟", "What comes next?",
            listOf("٢٧", "٣٦", "٤٨", "٥٤"), listOf("27", "36", "48", "54"), 10
        )

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val path = request.url.encodedPath
            val body = when (path) {
                "/api/v1/logic-cup/register" -> {
                    participantStatus = "REGISTERED"
                    """{"status":"OK"}"""
                }
                "/api/v1/logic-cup/start" -> {
                    participantStatus = "IN_PROGRESS"
                    """{"status":"OK"}"""
                }
                "/api/v1/logic-cup/submit" -> {
                    val buffer = Buffer()
                    checkNotNull(request.body).writeTo(buffer)
                    lastAnswers = buffer.readUtf8()
                    submissions++
                    participantStatus = "SUBMITTED"
                    if (dropReceipt && submissions == 1) throw IOException("Lost receipt")
                    """{"status":"OK"}"""
                }
                "/api/v1/logic-cup" -> adapter.toJson(NetworkLogicCup(
                    id = "cup-a", status = if (closed) "COMPLETED" else "ACTIVE",
                    titleAr = "كأس المنطق", titleEn = "Logic Cup",
                    descriptionAr = "تحدٍّ فردي عالمي", descriptionEn = "Global individual challenge",
                    eligibility = "OK", serverTime = 1_000, startsAt = 900, endsAt = 3_600_000,
                    durationMinutes = 15, totalQuestions = 1, participantStatus = participantStatus,
                    startedAt = 1_000.takeIf { participantStatus == "IN_PROGRESS" }?.toLong(),
                    deadline = 901_000.takeIf { participantStatus == "IN_PROGRESS" }?.toLong(),
                    score = if (closed) 10 else null, correctCount = if (closed) 1 else null,
                    rank = if (closed) 1 else null,
                    questions = if (participantStatus == "IN_PROGRESS") listOf(question) else emptyList(),
                    leaderboard = if (closed) listOf(NetworkLogicCupStanding(1, 1, 10, true)) else emptyList()
                ))
                else -> error("Unexpected HTTP path")
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toResponseBody(mediaType)).build()
        }
    }
}
