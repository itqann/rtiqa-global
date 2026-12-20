package com.rtiqa.mobile.ui.games.garden

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class GardenUiTest {
    @get:Rule val compose = createComposeRule()
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test
    fun arabicAppCanLearnEnglishTraceAndResumeTheSolvedQuestion() {
        val saved = mutableListOf<String>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    GardenContent(GardenProgress(), true, { saved.add(it.lesson.symbol) }, {})
                }
            }
        }
        compose.onNodeWithText("حروفي الإنجليزية").assertExists()
        tap("garden_ENGLISH")
        compose.onNodeWithTag("garden_word").assertTextEquals("apple")
        tap("garden_answer_0")
        compose.onNodeWithTag("garden_answer_0").assertIsNotEnabled()
        tap("garden_trace")
        tap("garden_guide_1")
        tap("garden_colour_2")
        compose.onNodeWithTag("garden_canvas").performScrollTo().performTouchInput { click(center) }
        compose.onNodeWithTag("garden_undo").assertIsEnabled()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("garden_colour_2").assertIsSelected()
        tap("garden_undo")
        compose.onNodeWithTag("garden_clear").assertIsNotEnabled()
        // The Done action is pinned above the scrollable drawing area.
        compose.onNodeWithTag("garden_done").assertIsDisplayed().performClick()
        compose.onNodeWithTag("garden_answer_0").assertIsNotEnabled()
        tap("garden_next")
        compose.onNodeWithTag("garden_word").assertTextEquals("bear")
        assertEquals(listOf("A"), saved)
    }

    @Test
    fun fruitCanOnlyBePickedOnceAndZeroIsPlayableInBothDigitForms() {
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                GardenContent(GardenProgress(), false, {}, {})
            }
        }
        tap("garden_NUMBERS")
        tap("garden_fruit_0")
        compose.onNodeWithTag("garden_fruit_0").assertIsNotEnabled()
        compose.onNodeWithTag("garden_basket").assertTextContains("In your basket · 1")
        tap("garden_digits")
        compose.onNodeWithTag("garden_answer_1").assertTextContains("١")
        tap("garden_picker")
        tap("garden_tile_0")
        compose.onNodeWithTag("garden_empty").assertExists()
        compose.onNodeWithTag("garden_fruit_0").assertDoesNotExist()
        tap("garden_answer_0")
        compose.onNodeWithTag("garden_feedback").assertTextContains("zero", substring = true)
    }

    @Test
    fun lastArabicLetterFinishesAShortRoundAndReturnsToDrawingStudio() {
        compose.setContent { MaterialTheme { GardenContent(GardenProgress(), false, {}, {}) } }
        tap("garden_ARABIC")
        tap("garden_picker")
        tap("garden_tile_27")
        compose.onNodeWithTag("garden_word").assertTextEquals("يَد")
        tap("garden_answer_27")
        tap("garden_next")
        compose.onNodeWithTag("garden_complete").assertExists()
        tap("garden_menu")
        tap("garden_studio")
        tap("garden_guide_1")
        compose.onNodeWithTag("garden_canvas").performScrollTo().performTouchInput { swipeLeft() }
        tap("garden_clear")
        compose.onNodeWithTag("garden_undo").assertIsNotEnabled()
    }

    @Test
    fun hintsRequireAnIndependentRetryAndSkippingATraceEarnsNothing() {
        val saved = mutableListOf<String>()
        compose.setContent {
            MaterialTheme { GardenContent(GardenProgress(), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_letters")
        compose.onNodeWithText("Hint").performScrollTo().performClick()
        tap("choice_A")
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        tap("journey_retry")
        tap("choice_A")
        tap("journey_next")
        tap("journey_check")
        compose.onNodeWithText("Skip without credit").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("journey.2.en.A.find"), saved) }
    }

    @Test
    fun countRequiresCollectingFruitAndTheLanguageCanChangeWithoutChangingTheApp() {
        val saved = mutableListOf<String>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme { GardenContent(GardenProgress(), true, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_language_en")
        tap("journey_count")
        compose.onNodeWithTag("choice_1").assertDoesNotExist()
        tap("journey_collect")
        restore.emulateSavedInstanceStateRestore()
        tap("choice_1")
        compose.runOnIdle { assertEquals(listOf("journey.2.en.count.1"), saved) }
    }

    @Test
    fun dictationRespondsToInputAndDoesNotCreditWrongAnswers() {
        val saved = mutableListOf<String>()
        val progress = journey(false).first { it.id == "words" }.missions.take(2).map { it.id }.toSet()
        compose.setContent {
            MaterialTheme { GardenContent(GardenProgress(progress), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_words")
        compose.onNodeWithTag("journey_write").performScrollTo().performTextInput("pear")
        tap("journey_check_write")
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        compose.onNodeWithTag("journey_write").performTextReplacement("apple")
        tap("journey_check_write")
        compose.runOnIdle { assertEquals(listOf("journey.2.en.A.write"), saved) }
    }

    @Test fun riverRestoresPartialWordAndCreditsOnlyTheFinishedCrossing() {
        val saved = mutableListOf<String>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme { GardenContent(GardenProgress(), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_words")
        compose.onNodeWithTag("journey_river").assertExists()
        tap("choice_a")
        tap("choice_p")
        restore.emulateSavedInstanceStateRestore()
        tap("choice_p")
        tap("choice_l")
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        tap("choice_e")
        compose.runOnIdle { assertEquals(listOf("journey.2.en.A.spell"), saved) }
        tap("journey_next")
        compose.onNodeWithTag("journey_river").assertDoesNotExist()
    }
    @Test fun cityResumeUsesIndependentProgressAndShowsNewDistricts() {
        val saved = mutableListOf<String>()
        val chapters = journey(false)
        val firstDone = chapters.first().missions.map { it.id }.toSet()
        compose.setContent {
            MaterialTheme { GardenContent(GardenProgress(firstDone), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        compose.onNodeWithTag("journey_world").assertExists()
        compose.onNodeWithTag("journey_resume").assertTextContains("Continue learning: Word keys")
        tap("journey_city")
        compose.onNodeWithText("You want to borrow a book. Choose the sign.").assertExists()
        tap("choice_Library")
        compose.runOnIdle { assertEquals(listOf("journey.2.en.city.0"), saved) }
    }

    @Test fun mosaicProgressSurvivesRestorationAndCreditsOnlyTheFullPattern() {
        val saved = mutableListOf<String>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme { GardenContent(GardenProgress(), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_workshop")
        compose.onNodeWithTag("journey_pattern").assertExists()
        tap("choice_🔵")
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        restore.emulateSavedInstanceStateRestore()
        tap("choice_🔺")
        compose.runOnIdle { assertEquals(listOf("journey.2.en.workshop.0"), saved) }
    }

    @Test fun visualAlternativeToSoundDoesNotGrantListeningMastery() {
        val saved = mutableListOf<String>()
        compose.setContent {
            MaterialTheme { GardenContent(GardenProgress(), false, {}, {}, { saved.add(it.id) }) }
        }
        tap("journey_start")
        tap("journey_slow_voice")
        compose.onNodeWithTag("journey_slow_voice").assertIsSelected()
        tap("journey_sounds")
        compose.onNodeWithTag("journey_example").assertExists()
        compose.onNodeWithTag("journey_example_slow").assertExists()
        compose.onNodeWithTag("choice_🐱").assertIsNotEnabled()
        tap("journey_visual_practice")
        compose.onNodeWithText("Try: 🐱 — Cat").assertExists()
        tap("choice_🐱")
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        tap("journey_retry")
        compose.onNodeWithTag("journey_visual_practice").assertExists()
    }
    @Test fun threeDimensionalBridgeCanBeBuiltAndCrossedWithTouchControls() {
        val saved = mutableListOf<String>()
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme {
                GardenContent(GardenProgress(), false, {}, {}, onAdventure = { saved.add(it.level.id) })
            }
        }
        tap("garden_3d")
        tap("world_BRIDGE_1")
        compose.onNodeWithTag("world_scene").assertExists()
        tap("world_forward")
        tap("world_interact")
        tap("world_forward")
        tap("world_interact")
        compose.onNodeWithTag("world_progress").assertTextContains("2 / 2", substring = true)
        restore.emulateSavedInstanceStateRestore()
        repeat(6) { tap("world_forward") }
        compose.runOnIdle { assertEquals(emptyList<String>(), saved) }
        tap("world_interact")
        compose.runOnIdle { assertEquals(listOf("world.1.en.bridge.1"), saved) }
        tap("world_next")
        compose.onNodeWithTag("world_progress").assertTextContains("0 / 3", substring = true)
    }
    @Test fun farmAndIslandCanBeCompletedWithTheSameTouchControls() {
        val saved = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                GardenContent(GardenProgress(), false, {}, {}, onAdventure = { saved.add(it.level.id) })
            }
        }
        tap("garden_3d")
        tap("world_FARM_1")
        repeat(2) { tap("world_right") }
        repeat(2) { tap("world_forward") }
        tap("world_interact")
        tap("world_forward")
        tap("world_interact")
        repeat(2) { tap("world_left") }
        repeat(5) { tap("world_forward") }
        tap("world_interact")
        compose.runOnIdle { assertEquals(listOf("world.1.en.farm.1"), saved) }
        tap("world_map")
        tap("world_ISLAND_1")
        val level = WorldLevel(WorldKind.ISLAND, 1, false)
        var x = 0
        var z = 0
        fun walkTo(target: WorldCell) {
            repeat(kotlin.math.abs(target.x - x)) { tap(if (target.x > x) "world_right" else "world_left") }
            repeat(kotlin.math.abs(target.z - z)) { tap(if (target.z > z) "world_forward" else "world_back") }
            x = target.x
            z = target.z
        }
        level.word.forEach { letter ->
            walkTo(level.objects.first { it.label == letter.toString() }.cell)
            tap("world_interact")
        }
        walkTo(level.goal)
        tap("world_interact")
        compose.runOnIdle { assertEquals(listOf("world.1.en.farm.1", "world.1.en.island.1"), saved) }
    }
}
