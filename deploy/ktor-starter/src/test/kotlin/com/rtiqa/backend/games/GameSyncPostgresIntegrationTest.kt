package com.rtiqa.backend.games

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.UUID

@Tag("postgres-integration")
class GameSyncPostgresIntegrationTest {

    private fun openConnection(): Connection = DriverManager.getConnection(
        "jdbc:postgresql://127.0.0.1:5432/rtiqa_integration",
        "rtiqa_test",
        "rtiqa_test"
    )

    private fun applyMigrationsUpToV15(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.execute(
                """
                DO $$
                BEGIN
                    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'rtiqa_runtime') THEN
                        CREATE ROLE rtiqa_runtime LOGIN NOINHERIT NOCREATEDB NOCREATEROLE NOBYPASSRLS CONNECTION LIMIT 16;
                    END IF;
                END $$;
                """.trimIndent()
            )
            statement.execute(
                """
                CREATE SCHEMA IF NOT EXISTS auth;
                CREATE TABLE auth.users(
                    id uuid PRIMARY KEY,
                    email_confirmed_at timestamptz DEFAULT now(),
                    banned_until timestamptz
                );
                CREATE TABLE auth.sessions(
                    id uuid PRIMARY KEY,
                    user_id uuid,
                    not_after timestamptz
                );
                CREATE SCHEMA mobile;
                CREATE TABLE mobile.schema_history(
                    version integer PRIMARY KEY,
                    filename text NOT NULL,
                    sha256 text NOT NULL,
                    applied_at timestamptz NOT NULL DEFAULT now()
                );
                SET LOCAL search_path = mobile, pg_catalog, pg_temp;
                """.trimIndent()
            )

            val migrations = listOf(
                1 to "V1__initial_schema.sql",
                2 to "V2__gradebook_foundation.sql",
                3 to "V3__class_teacher_assignments.sql",
                4 to "V4__global_user_sync_and_child_protection.sql",
                5 to "V5__global_tournaments_and_competitions.sql",
                6 to "V6__tournament_lifecycle_stages_teams_and_appeals.sql",
                7 to "V7__comprehensive_curriculum_and_interactive_learning.sql",
                8 to "V8__integrity_and_locales.sql",
                9 to "V9__runtime_boundary.sql",
                10 to "V10__localized_catalog.sql",
                11 to "V11__session_and_safeguarding.sql",
                12 to "V12__catalog_languages.sql",
                13 to "V13__privacy_and_usage.sql",
                14 to "V14__learning_progress.sql",
                15 to "V15__games_server_sync_and_rls.sql"
            )
            for ((version, file) in migrations) {
                val sql = checkNotNull(javaClass.getResourceAsStream("/db/migration/$file")) {
                    "Missing migration: $file"
                }.bufferedReader(Charsets.UTF_8).use { it.readText() }
                statement.execute(sql)
                statement.execute(
                    "INSERT INTO mobile.schema_history(version, filename, sha256) VALUES ($version, '$file', 'test')"
                )
            }
        }
    }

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
    fun `real postgres enforces RLS, rejects direct writes, computes server rewards, and dedupes replays`() {
        openConnection().use { connection ->
            connection.autoCommit = false
            try {
                applyMigrationsUpToV15(connection)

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

                // 1. Transaction management: Use SAVEPOINT when testing rejected operations
                // to prevent PostgreSQL from aborting the entire transaction block.
                val spDirectInsert = connection.setSavepoint()
                try {
                    connection.createStatement().executeUpdate(
                        "INSERT INTO mobile.user_game_records(user_id,session_id,game_type,difficulty,score,xp_earned) " +
                            "VALUES (mobile.actor(),'cheat_001','MATH_SPEED','EXPERT',1000,9999)"
                    )
                    fail("Direct insert into user_game_records must be rejected by RLS / permissions")
                } catch (e: SQLException) {
                    connection.rollback(spDirectInsert)
                }

                val spDirectUpdate = connection.setSavepoint()
                try {
                    connection.createStatement().executeUpdate(
                        "UPDATE mobile.profiles SET level_xp = 99999, coins = 99999 WHERE id = mobile.actor()"
                    )
                    fail("Direct update of profiles must be rejected by RLS / permissions")
                } catch (e: SQLException) {
                    connection.rollback(spDirectUpdate)
                }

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
