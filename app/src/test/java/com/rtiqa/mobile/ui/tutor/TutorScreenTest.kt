package com.rtiqa.mobile.ui.tutor

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.rtiqa.mobile.data.repository.TutorOwner
import com.rtiqa.mobile.data.repository.TutorTurn
import com.rtiqa.mobile.ui.screens.AiTutorScreen
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.TutorState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp")
class TutorScreenTest {
    @get:Rule val compose = createComposeRule()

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
            MaterialTheme { AiTutorScreen(TutorState(turns = turns, cloud = true), vm, false, true) }
        }
        compose.onNodeWithText("Rtiqa · Gemini").assertExists()
        compose.onNodeWithContentDescription("Attach image").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dictate question").assertIsDisplayed()
    }
}
