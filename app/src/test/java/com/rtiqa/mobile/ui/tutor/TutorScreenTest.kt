package com.rtiqa.mobile.ui.tutor

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.rtiqa.mobile.ui.screens.installedTutorVoice
import java.util.Locale
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.rtiqa.mobile.data.repository.TutorOwner
import com.rtiqa.mobile.data.repository.TutorTurn
import com.rtiqa.mobile.ui.screens.AiTutorScreen
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.TutorState
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class TutorScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun readerRequiresAnInstalledVoiceInTheSelectedLanguage() {
        fun voice(name: String, lang: String, network: Boolean, vararg features: String) =
            Voice(name, Locale.forLanguageTag(lang), 300, 300, network, features.toSet())
        val ar = voice("arabic", "ar-YE", false)
        val en = voice("english", "en-US", false)
        val others = setOf(en, voice("remote", "ar", true),
            voice("missing", "ar", false, TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        org.junit.Assert.assertNull(installedTutorVoice(others, "ar"))
        org.junit.Assert.assertEquals(ar, installedTutorVoice(others + ar, "ar"))
        org.junit.Assert.assertEquals(en, installedTutorVoice(others + ar, "en"))
    }

    @Test fun learnerCanEnableLocalModelWithoutLoginAndSeesGenerationLabel() {
        // Run the in-memory fake on the same looper that Compose drives under Robolectric.
        val vm = AiTutorViewModel(Dispatchers.Main.immediate)
        val model = TestTutorModel().apply { result = "يتشتّت الضوء الأزرق في الهواء أكثر من الضوء الأحمر." }
        val api = TutorFlowTest.Gateway(model)
        vm.bind(api, TutorOwner(null, null, null))
        compose.setContent {
            MaterialTheme { AiTutorScreen(vm.state.collectAsState().value, vm, true, false) }
        }
        compose.onNodeWithTag("tutor_model").performScrollTo().performClick()
        compose.onNodeWithTag("tutor_model_enable").performScrollTo().performClick()
        compose.onNodeWithTag("tutor_mode").assertTextContains("Qwen3", substring = true)
        val question = "لماذا تبدو السماء زرقاء؟"
        compose.onNodeWithText(question).assertIsEnabled().performClick()
        compose.runOnIdle {
            org.junit.Assert.assertNull(vm.state.value.issue)
            org.junit.Assert.assertEquals(question, model.received.single().question.lineSequence().first())
            org.junit.Assert.assertTrue(vm.state.value.turns.single().generated)
        }
        compose.onNodeWithText(checkNotNull(model.result)).assertExists()
        compose.onNodeWithText("رتقاء · نموذج على الجهاز").assertExists()
        compose.onNodeWithText("قد يخطئ النموذج", substring = true).assertExists()
        org.junit.Assert.assertTrue(api.requests.isEmpty())
    }

    @Test fun arabicGuestHasLocalToolsAndNoCloudUpload() {
        val vm = AiTutorViewModel()
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    AiTutorScreen(TutorState(owner = TutorOwner(null, null, null)), vm, true, false)
                }
            }
        }
        compose.onNodeWithTag("tutor_mode").assertTextContains("على الجهاز", substring = true)
        compose.onNodeWithText("اختبرني").assertIsDisplayed()
        compose.onNodeWithTag("tutor_cloud").assertDoesNotExist()
        compose.onNodeWithContentDescription("اختيار صورة").assertDoesNotExist()
        compose.onNodeWithTag("ai_send_button").assertIsNotEnabled()
        compose.onNodeWithTag("ai_chat_input").assertIsDisplayed()
    }

    @Test fun cloudAndOnDeviceRepliesStayDistinguishable() {
        val vm = AiTutorViewModel()
        val turns = listOf(TutorTurn("Earlier", "On this device", false), TutorTurn("Now", "Cloud answer", true))
        compose.setContent {
            MaterialTheme { AiTutorScreen(TutorState(turns = turns), vm, false, true) }
        }
        compose.onNodeWithText("Rtiqa · From server").assertExists()
        compose.onNodeWithContentDescription("Attach image").assertDoesNotExist()
        compose.onNodeWithContentDescription("Dictate question").assertDoesNotExist()
        compose.onNodeWithText("Daily exercise").assertExists()
    }

    @Test fun arabicChildCanCountRetryAndContinueWithoutTyping() {
        val vm = AiTutorViewModel()
        val api = TutorFlowTest.Gateway()
        vm.bind(api, TutorOwner(null, null, null))
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme { AiTutorScreen(vm.state.collectAsState().value, vm, true, false) }
            }
        }
        compose.onNodeWithTag("tutor_count").performClick()
        compose.onNodeWithTag("guided_question").assertTextContains("ثلاث تفاحات", substring = true)
        compose.onNodeWithTag("guided_sound").performClick()
        compose.onNodeWithTag("guided_apple_0").performScrollTo().performClick()
        compose.onNodeWithTag("guided_count").assertTextContains("١", substring = true)
        compose.onNodeWithTag("guided_option_0").performScrollTo().performClick()
        compose.onNodeWithTag("guided_count").assertTextContains("٠", substring = true)
        compose.onNodeWithTag("guided_option_0").assertIsNotEnabled()
        for (i in 0..4) compose.onNodeWithTag("guided_apple_$i").performScrollTo().performClick()
        compose.onNodeWithTag("guided_count").assertTextContains("٥", substring = true)
        compose.onNodeWithTag("guided_option_1").assertTextEquals("٥").performScrollTo().performClick()
        compose.onNodeWithTag("guided_next").performScrollTo().performClick()
        compose.onNodeWithTag("guided_count").assertTextContains("٠", substring = true)
        compose.onNodeWithTag("guided_back").performClick()
        compose.onNodeWithTag("ai_chat_input").assertIsDisplayed()
        org.junit.Assert.assertTrue(api.requests.isEmpty())
        org.junit.Assert.assertEquals(1, api.scores.values.single().completed)
    }

    @Test fun pathsIncludeGardenStoryAndUniversityInEnglish() {
        val vm = AiTutorViewModel()
        vm.bind(TutorFlowTest.Gateway(), TutorOwner(null, null, null))
        compose.setContent {
            MaterialTheme { AiTutorScreen(vm.state.collectAsState().value, vm, false, true) {} }
        }
        compose.onNodeWithTag("tutor_paths").performScrollTo().performClick()
        compose.onNodeWithTag("garden_open").assertExists()
        compose.onNodeWithTag("path_STORY").assertExists()
        compose.onNodeWithTag("path_DATA").performScrollTo().performClick()
        compose.onNodeWithTag("guided_question").assertTextContains("overall mean", substring = true)
        compose.onNodeWithTag("ai_chat_input").assertDoesNotExist()
    }
}
