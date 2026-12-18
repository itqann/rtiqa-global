package com.rtiqa.mobile.ui.games

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.mobile.data.local.RtiqaDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MathRoundResumeTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val key = MathDraftKey("owner-a", GameDifficulty.EASY, AgeGroup.KIDS)
    private fun initial(mode: MathPlayMode = MathPlayMode.SPEED) =
        MathRoundCheckpoint(UUID.randomUUID().toString(), 23, mode, startedAt = 10_000L, bootCount = 7)

    @Test fun confirmedAnswersSurviveDatabaseCloseAndReopenWithSameQuestions() = runBlocking {
        val name = "math-resume-" + UUID.randomUUID()
        fun open() = Room.databaseBuilder(context, RtiqaDatabase::class.java, name).build()
        val first = initial(MathPlayMode.MASTERY)
        val base = AdaptiveGameEngine.generateMathRound(key.difficulty, key.ageGroup, Random(first.seed))
        val answered = first.recordAnswer(base.first().correctAnswer + 1, 2300)
        val next = answered.advance(base.size, 13_000L)
        try {
            val initialDb = open()
            try {
                val store = MathRoundDraftStore(initialDb.mathRoundDraftDao())
                store.save(key, null, first)
                store.save(key, first, answered)
                store.save(key, answered, next)
            } finally { initialDb.close() }
            val reopenedDb = open()
            try {
                val store = MathRoundDraftStore(reopenedDb.mathRoundDraftDao())
                val restored = requireNotNull(store.load(key))
                assertEquals(next, restored)
                val before = MathRoundRules.plan(base, next.mode, next.answers.toIntArray(), next.seed) {
                    AdaptiveGameEngine.generateMathProblem(key.difficulty, key.ageGroup, it)
                }
                val after = MathRoundRules.plan(
                    AdaptiveGameEngine.generateMathRound(key.difficulty, key.ageGroup, Random(restored.seed)),
                    restored.mode, restored.answers.toIntArray(), restored.seed
                ) { AdaptiveGameEngine.generateMathProblem(key.difficulty, key.ageGroup, it) }
                assertEquals(before, after)
                assertNull(store.load(key.copy(owner = "owner-b")))
                assertNull(store.load(key.copy(owner = GamesViewModel.GUEST_OWNER_ID)))
                assertNull(store.load(key.copy(difficulty = GameDifficulty.HARD)))
                assertNull(store.load(key.copy(ageGroup = AgeGroup.JUNIORS)))
                assertTrue(runCatching { store.save(key, first, answered) }.isFailure)
                assertTrue(runCatching { store.remove(key, answered) }.isFailure)
                assertEquals(next, store.load(key))
            } finally { reopenedDb.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun challengeTimeCannotBeRenewedByRestartOrReboot() {
        val first = initial()
        val sameBoot = first.restore(22_000L, 7)
        assertEquals(first, sameBoot)
        assertEquals(48_000L, MathRoundRules.remainingMillis(key.difficulty, longArrayOf(), 12_000L))
        val expired = sameBoot.expire(key.difficulty, 75_000L).validate(key.difficulty)
        assertTrue(expired.ended)
        assertEquals(60_000L, expired.timeoutElapsed)
        val reboot = first.restore(1000L, 8).validate(key.difficulty)
        assertFalse(reboot.timed)
        assertEquals(MathPlayMode.PRACTICE, reboot.scoringMode)
        assertEquals(first.sessionId, reboot.sessionId)
        assertFalse(first.restore(22_000L, -1).timed)
        assertFalse(first.restore(1000L, 7).timed)
        val feedback = first.recordAnswer(4, 2000).restore(1000, 8)
        assertEquals(listOf(4), feedback.answers)
        assertTrue(feedback.feedback)
        assertFalse(feedback.timed)
        val training = initial(MathPlayMode.PRACTICE).restore(100_000, 7)
        assertEquals(100_000L, training.startedAt)
        assertEquals(MathPlayMode.PRACTICE, training.scoringMode)
    }

    @Test fun terminalCheckpointReplaysWithoutDuplicateLocalRewards() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java).build()
        try {
            val store = MathRoundDraftStore(db.mathRoundDraftDao())
            var state = initial(MathPlayMode.PRACTICE)
            store.save(key, null, state)
            val questions = AdaptiveGameEngine.generateMathRound(key.difficulty, key.ageGroup, Random(state.seed))
            questions.forEach { q ->
                val answered = state.recordAnswer(q.correctAnswer, 1500)
                store.save(key, state, answered)
                val advanced = answered.advance(questions.size, answered.startedAt + 1500)
                store.save(key, answered, advanced)
                state = advanced
            }
            assertTrue(state.ended)
            val restored = requireNotNull(store.load(key))
            assertEquals(state, restored)
            val submission = MathRoundRules.buildSubmission(restored.sessionId, key.difficulty, key.ageGroup,
                restored.scoringMode, questions, restored.answers.toIntArray(), restored.times.toLongArray())
            val repository = GameProgressRepository(db.gameRecordDao())
            val result = repository.submitCompletedRound(key.owner, false, submission)
            val replay = repository.submitCompletedRound(key.owner, false, submission)
            assertTrue(result.isNewlyRecorded)
            assertFalse(replay.isNewlyRecorded)
            assertEquals(result.record, replay.record)
            assertEquals(0, replay.record.coinsEarned)
            assertEquals(1, db.gameRecordDao().getTodayGameCount(key.owner, GameType.MATH_SPEED.name,
                repository.currentUtcDayKey(result.record.timestamp)))
            assertEquals(0, db.gameRecordDao().getTodayRewardRoundCount(key.owner, GameType.MATH_SPEED.name,
                repository.currentUtcDayKey(result.record.timestamp)))
            store.remove(key, restored)
            assertNull(store.load(key))
        } finally { db.close() }
    }

    @Test fun upgradePreservesQueuedAnswersAndIsolatesIdenticalRoundIds() {
        val name = "math-owner-migration-" + UUID.randomUUID()
        val factory = FrameworkSQLiteOpenHelperFactory()
        fun helper(version: Int) = factory.create(SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    RtiqaDatabase.MIGRATION_1_2.migrate(db)
                    db.execSQL("""INSERT INTO game_records VALUES(
                        'same-id','owner-a','MATH_SPEED','MEDIUM','JUNIORS',720,1000,2,3,67,0,0,
                        9,1,1770000000000,'2026-02-02','QUEUED_FOR_SYNC')""")
                    RtiqaDatabase.MIGRATION_2_3.migrate(db)
                    RtiqaDatabase.MIGRATION_3_4.migrate(db)
                    db.execSQL("UPDATE game_records SET mathSyncPayload='original answers'")
                    RtiqaDatabase.MIGRATION_4_5.migrate(db)
                    RtiqaDatabase.MIGRATION_5_6.migrate(db)
                }
            }).build())
        try {
            helper(1).use { it.writableDatabase }
            helper(6).use { helper ->
                val db = helper.writableDatabase
                db.execSQL("""INSERT OR REPLACE INTO game_records VALUES(
                    'same-id','owner-b','MATH_SPEED','EASY','KIDS',1000,1000,3,3,100,30,2,
                    9,3,1770000000000,'2026-02-02','SYNCED',1,'VERIFIED_ACHIEVEMENT',NULL)""")
                db.query("SELECT ownerUserId,score,mathSyncPayload FROM game_records ORDER BY ownerUserId").use {
                    assertEquals(2, it.count)
                    assertTrue(it.moveToFirst())
                    assertEquals("owner-a", it.getString(0))
                    assertEquals(720, it.getInt(1))
                    assertEquals("original answers", it.getString(2))
                    assertTrue(it.moveToNext())
                    assertEquals("owner-b", it.getString(0))
                    assertEquals(1000, it.getInt(1))
                }
            }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun versionFourToFiveMigrationPreservesExistingRecords() {
        val name = "math-migration-" + UUID.randomUUID()
        val factory = FrameworkSQLiteOpenHelperFactory()
        fun helper(version: Int) = factory.create(SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE game_records(sessionId TEXT PRIMARY KEY, score INTEGER NOT NULL)")
                    db.execSQL("INSERT INTO game_records VALUES('existing-record', 720)")
                }
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    assertEquals(4, oldVersion); assertEquals(5, newVersion)
                    RtiqaDatabase.MIGRATION_4_5.migrate(db)
                }
            }).build())
        try {
            helper(4).use { it.writableDatabase }
            helper(5).use { helper ->
                val db = helper.writableDatabase
                db.query("SELECT score FROM game_records WHERE sessionId='existing-record'").use {
                    assertTrue(it.moveToFirst()); assertEquals(720, it.getInt(0))
                }
                db.execSQL("INSERT INTO math_round_drafts VALUES('owner-a','EASY','KIDS','draft',0,'{}')")
                db.query("SELECT COUNT(*) FROM math_round_drafts").use {
                    assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
                }
            }
        } finally { context.deleteDatabase(name) }
    }
}
