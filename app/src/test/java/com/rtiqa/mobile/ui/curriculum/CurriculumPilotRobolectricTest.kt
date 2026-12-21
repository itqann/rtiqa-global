package com.rtiqa.mobile.ui.curriculum

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp")
class CurriculumPilotRobolectricTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun lesson() = checkNotNull(loadCurriculumPilot(context.assets))

    @Test fun realDebugAssetUsesExistingLessonParser() {
        val l = lesson()
        assertEquals(BODY_PILOT_ID, l.id)
        assertEquals("جسمي", l.title(true))
        assertEquals("My body", l.title(false))
        assertEquals(listOf("head", "torso", "limbs"), l.regions.map { it.id })
        assertEquals(4, l.payload.steps.size)
        assertEquals(2, l.payload.checkpoints.size)
        assertEquals(4, l.narration.size)
        assertTrue(l.narration.all { it.ar.isNotBlank() && it.en.isNotBlank() })
        assertEquals(0, l.payload.checkpoints[0].correctIndex)
        assertEquals(1, l.payload.checkpoints[1].correctIndex)
        assertTrue(l.payload.checkpoints[0].localizedQuestion(true).contains("الجذع"))
    }

    @Test fun malformedOrNonDraftAssetFailsClosed() {
        val raw = context.assets.open(BODY_PILOT_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertNull(parseCurriculumPilot("not json"))
        assertNull(parseCurriculumPilot(JSONObject(raw).put("mode", "PUBLISHED").toString()))
        assertNull(parseCurriculumPilot(JSONObject(raw).put("lesson_id", "OTHER").toString()))
        val bad = JSONObject(raw)
        bad.getJSONObject("interactive_payload").getJSONArray("checkpoints").getJSONObject(0).put("correct_index", 90)
        assertNull(parseCurriculumPilot(bad.toString()))
        assertNull(parseCurriculumPilot(" ".repeat(33_000)))
    }

    @Test fun touchRegionsAreBounded() {
        assertEquals(0, bodyRegionAt(0.5f, 0.17f))
        assertEquals(1, bodyRegionAt(0.5f, 0.48f))
        assertEquals(2, bodyRegionAt(0.23f, 0.56f))
        assertEquals(2, bodyRegionAt(0.45f, 0.85f))
        assertNull(bodyRegionAt(0.01f, 0.01f))
        assertNull(bodyRegionAt(0.99f, 0.99f))
    }

    @Test fun progressRequiresExplorationAndCorrectAnswers() {
        val l = lesson()
        var state = PilotProgress().advance(l)
        assertEquals(1, state.stage)
        assertFalse(state.canAdvance(l))
        state = state.visit(1).visit(1)
        assertEquals(1, state.visitedCount)
        assertFalse(state.canAdvance(l))
        state = state.visit(0).visit(2)
        assertTrue(state.canAdvance(l))
        state = state.advance(l).advance(l).advance(l)
        assertEquals(4, state.stage)
        assertFalse(state.choose(1).canAdvance(l))
        state = state.choose(0).advance(l)
        assertEquals(5, state.stage)
        assertFalse(state.choose(0).canAdvance(l))
        state = state.choose(1).advance(l)
        assertTrue(state.finished)
        assertEquals(state, state.advance(l))
        assertFalse(PilotProgress().visit(0).visitedCount > 0)
    }

    @Test fun learnerJourneyWorksInSmallOfflinePreviewWithArabicNarrationRequests() {
        val l = lesson()
        val voice = mutableListOf<String>()
        compose.setContent {
            MaterialTheme { CurriculumPilotContent(l, true, {}, { voice.add(it) }) }
        }
        fun clickTag(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick() }
        clickTag("pilot_listen")
        compose.runOnIdle { assertEquals(l.narration[0].ar, voice.last()) }
        clickTag("pilot_next")
        compose.onNodeWithTag("pilot_next").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("pilot_body_diagram").performScrollTo().performTouchInput {
            click(Offset(width * 0.50f, height * 0.17f))
        }
        clickTag("pilot_region_torso")
        clickTag("pilot_region_limbs")
        compose.onNodeWithTag("pilot_next").performScrollTo().assertIsEnabled()
        clickTag("pilot_next")
        clickTag("pilot_next")
        clickTag("pilot_next")
        clickTag("pilot_option_1")
        compose.onNodeWithTag("pilot_retry").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pilot_next").performScrollTo().assertIsNotEnabled()
        clickTag("pilot_option_0")
        compose.onNodeWithTag("pilot_correct").performScrollTo().assertIsDisplayed()
        clickTag("pilot_next")
        clickTag("pilot_option_1")
        clickTag("pilot_next")
        compose.onNodeWithTag("pilot_finished").performScrollTo().assertIsDisplayed()
        clickTag("pilot_restart")
        compose.onNodeWithTag("pilot_step_content").assertIsDisplayed()
    }

    @Test fun englishPreviewRestoresExplorationAndReportsMissingVoiceWithoutBlocking() {
        val l = lesson()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme { CurriculumPilotContent(l, false, {}, {}, speechUnavailable = true) }
        }
        compose.onNodeWithTag("pilot_speech_unavailable").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pilot_next").performScrollTo().performClick()
        compose.onNodeWithTag("pilot_region_head").performScrollTo().performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("pilot_next").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("pilot_region_torso").performScrollTo().performClick()
        compose.onNodeWithTag("pilot_region_limbs").performScrollTo().performClick()
        compose.onNodeWithTag("pilot_next").performScrollTo().assertIsEnabled()
    }
}
