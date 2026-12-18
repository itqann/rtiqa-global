package com.rtiqa.mobile

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rtiqa.mobile.data.local.RtiqaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.rtiqa.mobile.ui.games.*
import org.junit.After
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

    private var testDb: RtiqaDatabase? = null

    @After fun closeGameDatabase() {
        testDb?.close()
    }

    @Test fun offlineMatchingResultReplayAndArabicLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java).build()
        testDb = db
        val repository = GameProgressRepository(db.gameRecordDao())
        val count = AtomicInteger(0)
        val submitted = AtomicReference<GameRoundSubmission?>(null)
        val arabic = mutableStateOf(false)
        compose.setContent {
            val scope = rememberCoroutineScope()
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
                            scope.launch {
                                result = repository.submitCompletedRound("guest", false, sub)
                                count.incrementAndGet()
                            }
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
        val groups = (0..7).groupBy { label(it) }
        val pairs = groups.values
        assertEquals(4, pairs.size)
        assertTrue(pairs.all { it.size == 2 })
        compose.onNodeWithTag("memory_grid").performScrollToIndex(0)
        compose.onNodeWithTag("game_back_button").performClick()
        compose.onNodeWithTag("memory_continue").performClick()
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
        runBlocking {
            val saved = checkNotNull(repository.observeRecord("guest", round.sessionId).first())
            assertEquals(GameSyncStatus.LOCAL_ONLY, saved.syncStatus)
            assertEquals(100, saved.accuracyPercent)
            assertEquals(0, saved.coinsEarned)
            assertFalse(repository.submitCompletedRound("guest", false, round).isNewlyRecorded)
            assertEquals(1, repository.observeTotalCompletedCount("guest").first())

            // The same device can keep a guest history and two pending game types
            // without sending any requests from this isolated database.
            val owner = "offline-owner"
            val memory = round.copy(expectedOwnerKey = owner)
            val math = GameRoundSubmission(sessionId = "offline-math-01", gameType = GameType.MATH_SPEED,
                difficulty = GameDifficulty.EASY, ageGroup = AgeGroup.KIDS, correctCount = 1, totalCount = 1,
                mistakesCount = 0, durationSeconds = 5, comboPeak = 1, recordType = "TRAINING",
                items = listOf(GameItemTelemetry("2 + 3 = ?", "5", true, 5000L)), expectedOwnerKey = owner)
            assertTrue(repository.submitCompletedRound(owner, true, memory).isNewlyRecorded)
            val result = repository.submitCompletedRound(owner, true, math)
            assertTrue(result.isNewlyRecorded)
            assertFalse(repository.submitCompletedRound(owner, true, math).isNewlyRecorded)
            val dao = db.gameRecordDao()
            val day = repository.currentUtcDayKey(result.record.timestamp)
            assertEquals(1, dao.getTodayGameCount(owner, "MATH_SPEED", day))
            assertEquals(0, dao.getTodayRewardRoundCount(owner, "MATH_SPEED", day))
            val pending = dao.getPendingInsertRecords(owner)
            assertEquals(2, pending.size)
            assertNotNull(pending.single { it.sessionId == memory.sessionId }.pendingPayloadJson)
            assertNotNull(pending.single { it.sessionId == math.sessionId }.mathSyncPayload)
            assertTrue(dao.getPendingInsertRecords("guest").isEmpty())
        }
        compose.onNodeWithTag("game_result_card_MEMORY_MATRIX").assertIsDisplayed()
        compose.onNodeWithTag("memory_round_summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("memory_review_toggle").performScrollTo().performClick()
        val lastConcept = LogicAndMemoryBank.memoryConcepts(AgeGroup.KIDS).single { it.labelEn == groups.keys.last() }
        compose.onNodeWithText(lastConcept.factEn).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { arabic.value = true }
        compose.onNodeWithText(lastConcept.factAr).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("memory_review_3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("game_play_again_btn_MEMORY_MATRIX").performScrollTo().performClick()
        compose.onNodeWithText("ذاكرة المفاهيم والتركيز").assertIsDisplayed()
        compose.onNodeWithTag("memory_untimed_preview").assertIsDisplayed()
        assertEquals(1, count.get())
    }
}
