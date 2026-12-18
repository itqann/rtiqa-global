package com.rtiqa.mobile

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rtiqa.mobile.ui.games.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

/** Exercises the actual Compose screen on Android, without production credentials or network writes. */
@RunWith(AndroidJUnit4::class)
class MemoryGameplaySmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun offlineMatchingResultReplayAndArabicLayout() {
        val count = AtomicInteger(0)
        val submitted = AtomicReference<GameRoundSubmission?>(null)
        val arabic = mutableStateOf(false)
        compose.setContent {
            var result by remember { mutableStateOf<GameSubmissionResult?>(null) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic.value) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme {
                    MemoryGameScreen(
                        difficulty = GameDifficulty.EASY,
                        ageGroup = AgeGroup.KIDS,
                        isArabic = arabic.value,
                        submissionResult = result,
                        onBack = {},
                        onSubmitRound = { sub ->
                            submitted.set(sub)
                            count.incrementAndGet()
                            val evaluated = GameScoringEngine.evaluate(sub, 0, 0)
                            result = GameSubmissionResult(true, GameScoreRecord(
                                sessionId = sub.sessionId, gameType = sub.gameType, difficulty = sub.difficulty,
                                ageGroup = sub.ageGroup, score = evaluated.score, correctCount = sub.correctCount,
                                totalCount = sub.totalCount, accuracyPercent = evaluated.accuracyPercent,
                                xpEarned = evaluated.xpEarned, coinsEarned = evaluated.coinsEarned,
                                durationSeconds = sub.durationSeconds, comboPeak = sub.comboPeak,
                                syncStatus = GameSyncStatus.LOCAL_ONLY, isVerified = false, recordType = sub.recordType
                            ), evaluated.capReachedToday, evaluated.diminishedRewardApplied)
                        }
                    )
                }
            }
        }

        fun showCard(index: Int) {
            compose.onNodeWithTag("memory_grid").performScrollToIndex(index + 1)
        }
        fun label(index: Int): String {
            showCard(index)
            return compose.onNodeWithTag("memory_card_$index").fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription].single()
        }

        assertEquals("Hidden card 1", label(0))
        compose.onNodeWithTag("memory_grid").performScrollToIndex(0)
        compose.onNodeWithTag("memory_untimed_preview").performClick()
        val pairs = (0..7).groupBy { label(it) }.values
        assertEquals(4, pairs.size)
        assertTrue(pairs.all { it.size == 2 })
        compose.onNodeWithTag("memory_grid").performScrollToIndex(0)
        compose.onNodeWithTag("memory_start_round").performClick()
        assertEquals("Hidden card 1", label(0))
        for (pair in pairs) {
            for (index in pair) {
                showCard(index)
                compose.onNodeWithTag("memory_card_$index").performClick()
            }
        }
        compose.waitUntil(timeoutMillis = 5000) { count.get() == 1 }
        val round = checkNotNull(submitted.get())
        assertEquals(4, round.correctCount)
        assertEquals(0, round.mistakesCount)
        assertEquals(4, round.items.size)
        assertEquals("TRAINING", round.recordType)
        compose.onNodeWithTag("game_result_card_MEMORY_MATRIX").assertIsDisplayed()
        compose.runOnIdle { arabic.value = true }
        compose.onNodeWithTag("game_play_again_btn_MEMORY_MATRIX").performScrollTo().performClick()
        compose.onNodeWithText("ذاكرة المفاهيم والتركيز").assertIsDisplayed()
        compose.onNodeWithTag("memory_untimed_preview").assertIsDisplayed()
        assertEquals(1, count.get())
    }
}
