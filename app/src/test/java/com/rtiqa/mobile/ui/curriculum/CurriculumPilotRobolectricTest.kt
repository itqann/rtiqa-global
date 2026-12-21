package com.rtiqa.mobile.ui.curriculum

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp")
class CurriculumPilotRobolectricTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun body() = checkNotNull(loadCurriculumPilot(context.assets))
    private fun physics() = checkNotNull(loadCurriculumPilot(context.assets, PHYSICS_PILOT_ID))

    @Test fun sharedParserReadsBothRealDebugAssets() {
        val lessons = loadCurriculumPilots(context.assets)
        assertEquals(listOf(BODY_PILOT_ID, PHYSICS_PILOT_ID), lessons.map { it.id })
        val l = body()
        assertEquals("جسمي", l.title(true))
        assertEquals("My body", l.title(false))
        assertEquals(listOf("head", "torso", "limbs"), (l.blocks[1] as PilotBlock.Explore).regions.map { it.id })
        assertEquals(6, l.blocks.size)
        assertEquals(2, l.quizCount)
        assertEquals(9, physics().blocks.size)
        assertEquals(3, physics().quizCount)
        assertEquals("I = V ÷ R", (physics().blocks[3] as PilotBlock.Formula).formula)
        assertNull(loadCurriculumPilot(context.assets, "../anything"))
    }

    @Test fun malformedUnknownOrNonDraftAssetFailsClosed() {
        val raw = context.assets.open(BODY_PILOT_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertNull(parseCurriculumPilot("not json"))
        assertNull(parseCurriculumPilot(JSONObject(raw).put("mode", "PUBLISHED").toString()))
        assertNull(parseCurriculumPilot(JSONObject(raw).put("lesson_id", "OTHER").toString()))
        val bad = JSONObject(raw)
        bad.getJSONArray("blocks").getJSONObject(4).getJSONObject("payload_json").put("correct_index", 90)
        assertNull(parseCurriculumPilot(bad.toString()))
        val unknown = JSONObject(raw)
        unknown.getJSONArray("blocks").getJSONObject(0).put("block_type", "script")
        assertNull(parseCurriculumPilot(unknown.toString()))
        val injected = JSONObject(raw)
        injected.getJSONArray("blocks").getJSONObject(0).getJSONObject("payload_json").put("script", "run()")
        assertNull(parseCurriculumPilot(injected.toString()))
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

    @Test fun sharedStateEnforcesMasteryAndStableCheckpointRestoration() {
        val l = body()
        var state = PilotProgress().advance(l)
        assertEquals(1, state.stage)
        assertFalse(state.canAdvance(l))
        state = state.visit(1,l).visit(1,l)
        assertEquals(1, state.visitedCount)
        assertEquals(state, PilotProgress.decode(state.encode(l), l))
        state = state.visit(0,l).visit(2,l)
        assertTrue(state.canAdvance(l))
        state = state.advance(l).advance(l).advance(l)
        assertEquals(4, state.stage)
        state = state.choose(1,l)
        assertFalse(state.canAdvance(l))
        state = PilotProgress.decode(state.encode(l), l).choose(0,l).advance(l)
        assertEquals(0, state.firstTryCorrect)
        state = state.choose(1,l).advance(l)
        assertTrue(state.finished(l))
        assertEquals(1, state.firstTryCorrect)
        assertEquals(state, PilotProgress.decode(state.encode(l),l))
        assertEquals(PilotProgress(), PilotProgress.decode("finished|0|-1|-1|99|0",l))
        assertEquals(PilotProgress(), PilotProgress.decode("bad",l))

        val p = physics()
        var experiment = PilotProgress().choose(0,p).advance(p)
        assertFalse(experiment.canAdvance(p))
        assertEquals(experiment, experiment.recordSimulation(p,4))
        experiment = experiment.recordSimulation(p,8)
        assertEquals(2,experiment.stage)
        assertEquals(1.0,OhmsLawTrial.RESISTANCE.measure(8).current,0.0001)
        assertEquals(2.0,OhmsLawTrial.VOLTAGE.measure(8).current,0.0001)
    }

    @Test fun bodyJourneyWorksOfflineWithArabicNarrationAndRetry() {
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val l = body()
        val voice = mutableListOf<String>()
        compose.setContent { MaterialTheme { CurriculumPilotContent(l, true, {}, { voice.add(it) }) } }
        scrollClick("pilot_listen")
        compose.runOnIdle { assertEquals((l.blocks[0] as PilotBlock.Explanation).voice.ar, voice.last()) }
        next()
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        compose.onNodeWithTag("pilot_body_diagram").performScrollTo().performTouchInput {
            click(Offset(width * 0.50f, height * 0.17f))
        }
        scrollClick("pilot_region_torso")
        scrollClick("pilot_region_limbs")
        compose.onNodeWithTag("pilot_next").assertIsEnabled()
        repeat(3) { next() }
        scrollClick("pilot_option_1")
        compose.onNodeWithTag("pilot_retry").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        scrollClick("pilot_option_0")
        compose.onNodeWithTag("pilot_correct").performScrollTo().assertIsDisplayed()
        next()
        scrollClick("pilot_option_1")
        next()
        compose.onNodeWithTag("pilot_finished").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("pilot_restart").performClick()
        compose.onNodeWithTag("pilot_step_content").assertIsDisplayed()
    }

    @Test fun englishPhysicsJourneyUsesSameRendererAndMeasuresCurrentOffline() {
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val l = physics()
        val checkpoints = mutableListOf<String>()
        compose.setContent { MaterialTheme { CurriculumPilotContent(l, false, {}, {}, onCheckpoint = { checkpoints.add(it) }) } }
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        scrollClick("pilot_option_0")
        next()
        compose.onNodeWithTag("ohms_law_continue").performScrollTo().assertIsNotEnabled()
        repeat(2) { compose.onNodeWithContentDescription("Increase voltage").performScrollTo().performClick() }
        compose.onNodeWithTag("ohms_law_current").performScrollTo().assertTextEquals("Current now 2 amps")
        scrollClick("ohms_law_continue")
        repeat(2) { compose.onNodeWithContentDescription("Increase resistance").performScrollTo().performClick() }
        compose.onNodeWithTag("ohms_law_current").performScrollTo().assertTextEquals("Current now 1 amp")
        scrollClick("ohms_law_continue")
        compose.onNodeWithTag("pilot_formula").performScrollTo().assertIsDisplayed()
        repeat(3) { next() }
        scrollClick("pilot_option_0")
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        scrollClick("pilot_option_1"); next()
        scrollClick("pilot_option_0"); next()
        scrollClick("pilot_option_2"); next()
        compose.onNodeWithTag("pilot_finished").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val saved = PilotProgress.decode(checkpoints.last(),l)
            assertTrue(saved.finished(l))
            assertEquals(2,saved.firstTryCorrect)
        }
    }

    @Test fun englishPreviewRestoresExplorationAndReportsMissingVoiceWithoutBlocking() {
        val l = body()
        val restore = StateRestorationTester(compose)
        restore.setContent { MaterialTheme { CurriculumPilotContent(l, false, {}, {}, speechUnavailable = true) } }
        compose.onNodeWithTag("pilot_speech_unavailable").performScrollTo().assertIsDisplayed()
        next()
        scrollClick("pilot_region_head")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        scrollClick("pilot_region_torso")
        scrollClick("pilot_region_limbs")
        compose.onNodeWithTag("pilot_next").assertIsEnabled()
    }

    @Test fun realRoutePersistsOfflinePerLearnerAndLesson() {
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val user = mutableStateOf("pilot-owner-a")
        compose.setContent {
            val scope = rememberCoroutineScope()
            MaterialTheme { CurriculumPilotScreen(false, user.value, scope, {}) }
        }
        fun open(id: String) {
            scrollClick("pilot_entry_$id")
            compose.waitUntil(8_000) {
                compose.onAllNodes(androidx.compose.ui.test.hasTestTag("pilot_next")).fetchSemanticsNodes().isNotEmpty()
            }
        }
        open(BODY_PILOT_ID)
        next()
        scrollClick("pilot_region_head")
        compose.onNodeWithTag("pilot_back").performClick()
        open(BODY_PILOT_ID)
        compose.onNodeWithTag("pilot_explored").performScrollTo().assertTextEquals("Explored 1 of 3 regions")
        compose.onNodeWithTag("pilot_back").performClick()
        open(PHYSICS_PILOT_ID)
        compose.onNodeWithTag("pilot_question").assertIsDisplayed()
        compose.onNodeWithTag("pilot_next").assertIsNotEnabled()
        compose.onNodeWithTag("pilot_back").performClick()
        compose.runOnIdle { user.value = "pilot-owner-b" }
        open(BODY_PILOT_ID)
        compose.onNodeWithTag("pilot_step_content").assertIsDisplayed()
        compose.onNodeWithTag("pilot_next").assertIsEnabled()
    }

    private fun scrollClick(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun next() = compose.onNodeWithTag("pilot_next").performClick()
}
