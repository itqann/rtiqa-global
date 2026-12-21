package com.rtiqa.mobile.ui.lessons

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.feature.lessons.pilot.OhmsLawPilotEntry
import com.rtiqa.feature.lessons.pilot.OhmsLawPilotScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class OhmsLawPilotTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun guestCompletesLessonWithNoNetworkAndResumesAfterLeaving() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).setActiveNetworkInfo(null)
        compose.setContent {
            var open by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            MaterialTheme {
                if (open) {
                    OhmsLawPilotRoute(null, isArabic = false, writeScope = scope, onBack = { open = false })
                } else {
                    OhmsLawPilotEntry(isArabic = false, onOpen = { open = true })
                }
            }
        }

        openLesson()
        compose.onNodeWithTag("ohms_law_continue").assertIsNotEnabled()
        choose(0)
        next()
        assertCurrent("Current now 1 amp")
        adjust("Decrease voltage")
        assertCurrent("Current now 0.5 amps")
        adjust("Decrease voltage")
        assertCurrent("Current now 0 amps")
        compose.onNodeWithContentDescription("Decrease voltage").assertIsNotEnabled()
        repeat(4) { adjust("Increase voltage") }
        assertCurrent("Current now 2 amps")
        next()

        compose.onNodeWithContentDescription("Back to courses").performClick()
        openLesson()
        compose.onNodeWithText("Change the resistance").assertIsDisplayed()
        assertCurrent("Current now 2 amps")
        repeat(2) { adjust("Increase resistance") }
        assertCurrent("Current now 1 amp")
        next()

        compose.onNodeWithText("You predicted “It halves.” In the first experiment, current doubled from 1 to 2 amps.")
            .performScrollTo().assertIsDisplayed()
        next()

        choose(0)
        next()
        compose.onNodeWithText("Incorrect. Put voltage on top and resistance underneath. 6 volts divided by 3 ohms gives 2 amps.")
            .performScrollTo().assertIsDisplayed()
        next()
        choose(0)
        next()
        next()
        choose(2)
        next()
        next()

        compose.onNodeWithText("2 of 3 correct").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to courses").performClick()
        openLesson()
        compose.onNodeWithText("2 of 3 correct").performScrollTo().assertIsDisplayed()
        next()
        compose.onNodeWithText("Question 1 of 3").assertIsDisplayed()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun arabicRtlSupportsLargeTextKeyboardAndStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale = 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    OhmsLawPilotScreen(
                        isArabic = true,
                        initialCheckpoint = "CHECK|2|false|0,1,2",
                        onCheckpoint = {},
                        onBack = {}
                    )
                }
            }
        }
        val choice = compose.onNodeWithTag("ohms_law_choice_2").performScrollTo()
        choice.performSemanticsAction(SemanticsActions.RequestFocus)
        choice.performKeyInput { pressKey(Key.Enter) }
        choice.assertIsSelected()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("ohms_law_choice_2").assertIsSelected()
        next()

        val increase = compose.onNodeWithContentDescription("زيادة الجهد").performScrollTo()
        increase.performSemanticsAction(SemanticsActions.RequestFocus)
        increase.performKeyInput { pressKey(Key.Enter) }
        assertCurrent("التيار الآن ١٫٥ أمبير")
        restoration.emulateSavedInstanceStateRestore()
        assertCurrent("التيار الآن ١٫٥ أمبير")
        adjust("زيادة الجهد")
        compose.onNodeWithTag("ohms_law_continue").performScrollTo().assertIsEnabled()
        next()
        compose.onNodeWithText("غيّر المقاومة").performScrollTo().assertIsDisplayed()
    }

    private fun openLesson() {
        compose.onNodeWithTag("ohms_law_entry").performClick()
        compose.waitUntil(timeoutMillis = 8_000) {
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
                .fetchSemanticsNodes().any { node ->
                    node.config[SemanticsProperties.Text].any { it.text == "Ohm’s law" }
                }
        }
    }

    private fun choose(index: Int) = compose.onNodeWithTag("ohms_law_choice_$index").performScrollTo().performClick()

    private fun next() = compose.onNodeWithTag("ohms_law_continue").performScrollTo().performClick()

    private fun adjust(description: String) = compose.onNodeWithContentDescription(description).performScrollTo().performClick()

    private fun assertCurrent(text: String) {
        compose.onNodeWithTag("ohms_law_current")
            .assertTextEquals(text)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }
}
