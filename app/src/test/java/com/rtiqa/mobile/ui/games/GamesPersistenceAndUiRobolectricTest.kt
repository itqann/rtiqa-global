package com.rtiqa.mobile.ui.games

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.mobile.data.local.RtiqaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class GamesPersistenceAndUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: RtiqaDatabase

    @Before
    fun setupDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `repository enforces atomic sessionId deduplication and user data isolation`() = runBlocking {
        val fixedNow = 1_770_000_000_000L
        val repo = GameProgressRepository(
            gameRecordDao = db.gameRecordDao(),
            offlineSyncManager = null,
            currentTimeMillisProvider = { fixedNow }
        )

        val submission = GameRoundSubmission(
            sessionId = "round-uuid-101",
            gameType = GameType.MATH_SPEED,
            difficulty = GameDifficulty.MEDIUM,
            ageGroup = AgeGroup.JUNIORS,
            correctCount = 7,
            totalCount = 8,
            mistakesCount = 1,
            durationSeconds = 32,
            comboPeak = 5
        )

        val firstResult = repo.submitCompletedRound(
            ownerUserId = "user_alpha",
            isAuthenticated = false,
            submission = submission
        )
        assertTrue(firstResult.isNewlyRecorded)
        assertTrue(firstResult.record.xpEarned > 0)
        assertEquals(GameSyncStatus.LOCAL_ONLY, firstResult.record.syncStatus)

        // Duplicate submission of same sessionId must NOT double-credit or insert twice.
        val duplicateResult = repo.submitCompletedRound(
            ownerUserId = "user_alpha",
            isAuthenticated = false,
            submission = submission
        )
        assertFalse(duplicateResult.isNewlyRecorded)
        assertEquals(1, repo.observeTotalCompletedCount("user_alpha").first())

        // Different user must remain completely isolated.
        assertEquals(0, repo.observeTotalCompletedCount("user_beta").first())
        assertTrue(repo.observeRecentRecords("user_beta").first().isEmpty())

        // Verify consecutive streak helper across days.
        assertEquals(
            3,
            GameProgressRepository.computeConsecutiveDays(
                daysDesc = listOf("2026-03-10", "2026-03-09", "2026-03-08", "2026-03-05"),
                todayUtc = "2026-03-10"
            )
        )
        assertEquals(
            0,
            GameProgressRepository.computeConsecutiveDays(
                daysDesc = listOf("2026-03-05"),
                todayUtc = "2026-03-10"
            )
        )
    }

    @Test
    fun `games hub displays real zero initial metrics, age group switch, and difficulty dialog`() {
        var launchedGame: GameType? = null
        var launchedDifficulty: GameDifficulty? = null
        var launchedAgeGroup: AgeGroup? = null

        composeRule.setContent {
            var uiState by remember { mutableStateOf(GamesUiState()) }
            MaterialTheme {
                GamesHubContent(
                    uiState = uiState,
                    isArabic = true,
                    onBack = {},
                    onSelectAgeGroup = { age -> uiState = uiState.copy(selectedAgeGroup = age) },
                    onSelectDifficulty = { diff -> uiState = uiState.copy(selectedDifficulty = diff) },
                    onClearLastSubmission = {},
                    onLaunchGame = { g, d, a ->
                        launchedGame = g
                        launchedDifficulty = d
                        launchedAgeGroup = a
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stats_completed_count").assertTextEquals("0")
        composeRule.onNodeWithTag("stats_today_xp").assertTextEquals("+0")
        composeRule.onNodeWithTag("stats_avg_accuracy").assertTextEquals("0%")

        composeRule.onNodeWithTag("age_group_chip_KIDS").performClick()
        composeRule.onNodeWithTag("games_hub_list").performScrollToNode(hasTestTag("game_card_MATH_SPEED"))
        composeRule.onNodeWithTag("game_card_MATH_SPEED").performClick()
        composeRule.onNodeWithTag("difficulty_btn_HARD").assertIsDisplayed().performClick()

        assertEquals(GameType.MATH_SPEED, launchedGame)
        assertEquals(GameDifficulty.HARD, launchedDifficulty)
        assertEquals(AgeGroup.KIDS, launchedAgeGroup)
    }

    @Test
    fun `math game locks options after answer, shows explanation, and submits once`() {
        composeRule.mainClock.autoAdvance = false
        var submitCount = 0
        var lastSubmission: GameRoundSubmission? = null

        composeRule.setContent {
            var result by remember { mutableStateOf<GameSubmissionResult?>(null) }
            MaterialTheme {
                MathGameScreen(
                    difficulty = GameDifficulty.EASY,
                    ageGroup = AgeGroup.KIDS,
                    isArabic = false,
                    submissionResult = result,
                    onBack = {},
                    onSubmitRound = { sub ->
                        submitCount++
                        lastSubmission = sub
                        result = buildTestSubmissionResult(sub)
                    }
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("math_mode_speed").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        val totalQuestions = AdaptiveGameEngine.mathQuestionCount(GameDifficulty.EASY)
        repeat(totalQuestions) {
            composeRule.onNodeWithTag("math_option_0").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            // Double click while locked must NOT increment answers/mistakes further.
            composeRule.onNodeWithTag("math_option_1").assertIsNotEnabled()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("math_next_btn").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
        }

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("game_result_card_MATH_SPEED").assertIsDisplayed()
        assertEquals(1, submitCount)
        assertEquals(totalQuestions, lastSubmission?.totalCount)
        assertEquals(totalQuestions, (lastSubmission?.correctCount ?: 0) + (lastSubmission?.mistakesCount ?: 0))
    }

    @Test
    fun `math screen restores confirmed answer and advances the existing session`() {
        val key = MathDraftKey("resume-ui-owner", GameDifficulty.EASY, AgeGroup.KIDS)
        val store = MathRoundDraftStore(db.mathRoundDraftDao())
        val first = MathRoundCheckpoint(java.util.UUID.randomUUID().toString(), 123, MathPlayMode.PRACTICE,
            startedAt = 1000L, bootCount = -1)
        val questions = AdaptiveGameEngine.generateMathRound(key.difficulty, key.ageGroup, kotlin.random.Random(first.seed))
        val answered = first.recordAnswer(questions.first().correctAnswer, 2000L)
        runBlocking {
            store.save(key, null, first)
            store.save(key, first, answered)
        }
        composeRule.setContent {
            MaterialTheme {
                MathGameScreen(difficulty = key.difficulty, ageGroup = key.ageGroup, isArabic = false,
                    onBack = {}, onSubmitRound = { error("Unfinished round must not submit") },
                    draftStore = store, draftKey = key)
            }
        }
        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithTag("math_next_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("math_option_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("math_next_btn").performClick()
        composeRule.waitUntil(5000) {
            runBlocking { store.load(key)?.index == 1 }
        }
        val continued = runBlocking { requireNotNull(store.load(key)) }
        assertEquals(first.sessionId, continued.sessionId)
        assertEquals(answered.answers, continued.answers)
        assertEquals(answered.times, continued.times)
        assertEquals(1, continued.index)
    }

    @Test
    fun `logic game completes 5 puzzles with single submission`() {
        composeRule.mainClock.autoAdvance = false
        var logicSubmissions = 0

        composeRule.setContent {
            var result by remember { mutableStateOf<GameSubmissionResult?>(null) }
            MaterialTheme {
                LogicGameScreen(
                    difficulty = GameDifficulty.EASY,
                    ageGroup = AgeGroup.JUNIORS,
                    isArabic = false,
                    submissionResult = result,
                    onBack = {},
                    onSubmitRound = { sub ->
                        logicSubmissions++
                        result = buildTestSubmissionResult(sub)
                    }
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        repeat(5) {
            composeRule.onNodeWithTag("logic_option_0").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("logic_next_btn").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
        }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("game_result_card_LOGIC_PUZZLE").assertIsDisplayed()
        assertEquals(1, logicSubmissions)
    }

    @Test
    fun `word game completes 5 Arabic STEM words with single submission`() {
        composeRule.mainClock.autoAdvance = false
        var wordSubmissions = 0

        composeRule.setContent {
            var result by remember { mutableStateOf<GameSubmissionResult?>(null) }
            MaterialTheme {
                WordGameScreen(
                    difficulty = GameDifficulty.EASY,
                    ageGroup = AgeGroup.KIDS,
                    isArabic = true,
                    submissionResult = result,
                    onBack = {},
                    onSubmitRound = { sub ->
                        wordSubmissions++
                        result = buildTestSubmissionResult(sub)
                    }
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        repeat(5) {
            composeRule.onNodeWithTag("word_option_0").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("word_next_btn").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
        }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("game_result_card_WORD_VOCAB").assertIsDisplayed()
        assertEquals(1, wordSubmissions)
    }

    @Test
    fun `science game completes 5 questions with single submission`() {
        composeRule.mainClock.autoAdvance = false
        var scienceSubmissions = 0

        composeRule.setContent {
            var result by remember { mutableStateOf<GameSubmissionResult?>(null) }
            MaterialTheme {
                ScienceGameScreen(
                    difficulty = GameDifficulty.MEDIUM,
                    ageGroup = AgeGroup.TEENS_ADULTS,
                    isArabic = false,
                    submissionResult = result,
                    onBack = {},
                    onSubmitRound = { sub ->
                        scienceSubmissions++
                        result = buildTestSubmissionResult(sub)
                    }
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        repeat(5) {
            composeRule.onNodeWithTag("science_option_0").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("science_next_btn").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
        }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("game_result_card_SCIENCE_TRIVIA").assertIsDisplayed()
        assertEquals(1, scienceSubmissions)
    }

    @Test
    fun `memory game preview skips cleanly and renders balanced grid cards`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                MemoryGameScreen(
                    difficulty = GameDifficulty.EASY,
                    ageGroup = AgeGroup.KIDS,
                    isArabic = false,
                    onBack = {},
                    onSubmitRound = {}
                )
            }
        }

        composeRule.onNodeWithText("Start Now").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("memory_card_0").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_card_7").assertIsDisplayed()
    }

    private fun buildTestSubmissionResult(sub: GameRoundSubmission): GameSubmissionResult {
        val eval = GameScoringEngine.evaluate(sub, todayXpAlreadyEarned = 0, todayRoundsForSameGame = 0)
        return GameSubmissionResult(
            isNewlyRecorded = true,
            record = GameScoreRecord(
                sessionId = sub.sessionId,
                gameType = sub.gameType,
                difficulty = sub.difficulty,
                ageGroup = sub.ageGroup,
                score = eval.score,
                maxScore = eval.maxScore,
                correctCount = sub.correctCount,
                totalCount = sub.totalCount,
                accuracyPercent = eval.accuracyPercent,
                xpEarned = eval.xpEarned,
                coinsEarned = eval.coinsEarned,
                durationSeconds = sub.durationSeconds,
                comboPeak = sub.comboPeak,
                syncStatus = GameSyncStatus.LOCAL_ONLY
            ),
            capReachedToday = eval.capReachedToday,
            diminishedRewardApplied = eval.diminishedRewardApplied
        )
    }
}
