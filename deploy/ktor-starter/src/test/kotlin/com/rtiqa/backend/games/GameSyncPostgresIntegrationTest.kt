package com.rtiqa.backend.games

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection
import com.rtiqa.backend.database.ReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.sync.UserSyncRepository
import java.sql.SQLException
import java.util.UUID

@Tag("postgres-integration")
class GameSyncPostgresIntegrationTest {

    private fun setRuntimeActor(connection: Connection, userId: UUID?) {
        connection.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
        connection.prepareStatement(
            "SELECT set_config('search_path','pg_catalog,mobile,pg_temp',true), set_config('app.current_user_id',?,true)"
        ).use { stmt ->
            stmt.setString(1, userId?.toString().orEmpty())
            stmt.execute()
        }
    }

    @Test
    fun releaseEnforcesGameStorageAndAccountBoundaries() {
        openReleaseFixture().use { connection ->
            connection.autoCommit = false
            try {
                applyReleaseSchema(connection)

                val userA = UUID.randomUUID()
                val userB = UUID.randomUUID()

                for ((uid, email, name) in listOf(
                    Triple(userA, "player.a@example.invalid", "Player A"),
                    Triple(userB, "player.b@example.invalid", "Player B")
                )) {
                    connection.prepareStatement("INSERT INTO auth.users(id) VALUES (?)").use {
                        it.setObject(1, uid); it.executeUpdate()
                    }
                    connection.prepareStatement("INSERT INTO mobile.profiles(id, email, name) VALUES (?, ?, ?)").use {
                        it.setObject(1, uid); it.setString(2, email); it.setString(3, name); it.executeUpdate()
                    }
                }

                // Switch to restricted runtime role exactly like Ktor production connections
                setRuntimeActor(connection, userA)

                fun denied(sql: String) {
                    val sp = connection.setSavepoint()
                    val error = assertThrows(SQLException::class.java) {
                        connection.createStatement().use { it.execute(sql) }
                    }
                    connection.rollback(sp)
                    assertEquals("42501", error.sqlState)
                }
                denied("UPDATE mobile.profiles SET level_xp=99999 WHERE id=mobile.actor()")
                if (!ReleaseSchema.gameSync) {
                    denied("INSERT INTO mobile.user_game_records(user_id,game_type,difficulty,score,xp_earned) " +
                        "VALUES (mobile.actor(),'MATH_SPEED','EASY',100,9999)")
                    denied("SELECT * FROM mobile.user_game_records")
                    val users = UserSyncRepository()
                    assertEquals(userA.toString(), users.getUserProfile(connection, userA)?.userId)
                    assertNull(users.getUserProfile(connection, userB))
                    setRuntimeActor(connection, userB)
                    assertNull(users.getUserProfile(connection, userA))
                    assertEquals(userB.toString(), users.getUserProfile(connection, userB)?.userId)
                    return
                }
                denied("INSERT INTO mobile.user_game_records(user_id,session_id,game_type,difficulty,score,xp_earned) " +
                    "VALUES (mobile.actor(),'cheat_001','MATH_SPEED','EXPERT',1000,9999)")
                denied("UPDATE mobile.profiles SET level_xp=99999, coins=99999 WHERE id=mobile.actor()")

                // 2. Sync legitimate verified batch via GameSyncRepository (matches V15 SQL function + Kotlin policy)
                val repo = GameSyncRepository()
                val round1 = GameSessionSyncItemDto(
                    sessionId = "pg_round_001",
                    gameType = "MATH_SPEED",
                    difficulty = "HARD",
                    ageGroup = "JUNIORS",
                    correctCount = 3,
                    totalCount = 3,
                    mistakesCount = 0,
                    durationSeconds = 25,
                    comboPeak = 3,
                    recordType = "VERIFIED_ACHIEVEMENT",
                    items = listOf(
                        GameItemTelemetryDto("15 + 12 = ?", "27", isCorrect = true, responseTimeMs = 5000),
                        GameItemTelemetryDto("40 - 15 = ?", "25", isCorrect = true, responseTimeMs = 6000),
                        GameItemTelemetryDto("8 * 4 = ?", "32", isCorrect = true, responseTimeMs = 6000)
                    ),
                    playedAt = System.currentTimeMillis() - 120_000L
                )
                val expected1 = GameScoringPolicy.evaluate(round1, todayXpAlreadyEarned = 0, todayRoundsForSameGame = 0)
                val batchRes = repo.syncRounds(connection, userA, listOf(round1))

                assertTrue(batchRes.success)
                val res1 = batchRes.results.single()
                assertTrue(res1.newlyRecorded)
                assertTrue(res1.isVerified)
                assertEquals("VERIFIED_ACHIEVEMENT", res1.recordType)
                assertEquals(expected1.score, res1.score)
                assertEquals(expected1.accuracyPercent, res1.accuracyPercent)
                assertEquals(expected1.xpEarned, res1.xpEarned)
                assertEquals(expected1.coinsEarned, res1.coinsEarned)
                assertEquals(expected1.xpEarned, batchRes.totalXp)
                assertEquals(expected1.coinsEarned, batchRes.totalCoins)

                // 3. Test TRAINING mode round: awards nominal practice XP (<= 5) and 0 coins
                val trainingRound = GameSessionSyncItemDto(
                    sessionId = "pg_training_001",
                    gameType = "MATH_SPEED",
                    difficulty = "EASY",
                    ageGroup = "JUNIORS",
                    correctCount = 2,
                    totalCount = 2,
                    mistakesCount = 0,
                    durationSeconds = 15,
                    comboPeak = 2,
                    recordType = "TRAINING"
                )
                val trainingBatchRes = repo.syncRounds(connection, userA, listOf(trainingRound))
                val trainingRes = trainingBatchRes.results.single()
                assertTrue(trainingRes.newlyRecorded)
                assertFalse(trainingRes.isVerified)
                assertEquals("TRAINING", trainingRes.recordType)
                assertTrue(trainingRes.xpEarned in 1..5)
                assertEquals(0, trainingRes.coinsEarned)

                // 4. Replaying the exact same sessionId must NOT double-credit XP/coins
                val replayRes = repo.syncRounds(connection, userA, listOf(round1))
                assertFalse(replayRes.results.single().newlyRecorded)
                assertEquals(batchRes.totalXp + trainingRes.xpEarned, replayRes.totalXp)
                assertEquals(batchRes.totalCoins, replayRes.totalCoins)

                // 5. Diminishing returns on 6th same-game round & daily 600 XP cap enforcement
                val extraRounds = (2..10).map { idx ->
                    GameSessionSyncItemDto(
                        sessionId = "pg_round_00$idx",
                        gameType = "MATH_SPEED",
                        difficulty = "EXPERT",
                        ageGroup = "TEENS_ADULTS",
                        correctCount = 10,
                        totalCount = 10,
                        mistakesCount = 0,
                        durationSeconds = 30,
                        comboPeak = 10,
                        recordType = "VERIFIED_ACHIEVEMENT",
                        items = (1..10).map { qIdx ->
                            GameItemTelemetryDto("$qIdx + 10 = ?", "${qIdx + 10}", isCorrect = true, responseTimeMs = 2500)
                        },
                        playedAt = System.currentTimeMillis() - (idx * 60_000L)
                    )
                }
                val batch2 = repo.syncRounds(connection, userA, extraRounds)
                assertTrue(batch2.results[4].diminishedRewardApplied) // 6th verified round of MATH_SPEED
                assertTrue(batch2.todayGameXp <= GameScoringPolicy.DAILY_GAME_XP_CAP)
                assertEquals(batch2.todayGameXp, batch2.totalXp)

                // 6. Switch runtime actor to userB -> strict RLS account isolation
                setRuntimeActor(connection, userB)
                val historyB = repo.getGameHistory(connection, userB, 50)
                assertNotNull(historyB)
                assertEquals(0, historyB!!.totalRounds)
                assertEquals(0, historyB.totalXp)
                assertTrue(historyB.records.isEmpty())

                // Even querying table without WHERE as rtiqa_runtime sees 0 rows of userA
                connection.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT COUNT(*) FROM mobile.user_game_records").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(0, rs.getInt(1))
                    }
                }
                // Passing userA's UUID while actor() is userB also returns null due to RLS on profiles & records
                assertNull(repo.getGameHistory(connection, userA, 50))
            } finally {
                connection.rollback()
            }
        }
    }
}
