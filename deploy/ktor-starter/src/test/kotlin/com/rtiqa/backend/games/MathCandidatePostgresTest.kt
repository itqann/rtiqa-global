package com.rtiqa.backend.games

import com.rtiqa.backend.database.ReleaseSchema
import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.util.UUID

/** Exercise the real V14 -> V17 upgrade as well as math persistence on the resulting schema. */
@Tag("postgres-integration")
class MathCandidatePostgresTest {
    private fun candidate(connection: Connection, version: Int, filename: String) {
        require(version in 15..17)
        val source = Path.of("src/main/resources/db/migration", filename)
        check(Files.isRegularFile(source)) { "Missing isolated candidate migration: $filename" }
        connection.createStatement().use { statement ->
            statement.execute(Files.readString(source))
            statement.execute("INSERT INTO mobile.schema_history(version,filename,sha256) VALUES ($version,'$filename','test')")
        }
    }

    private fun actor(connection: Connection, userId: UUID) {
        connection.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
        connection.prepareStatement("SELECT set_config('search_path','pg_catalog,mobile,pg_temp',true), set_config('app.current_user_id',?,true)").use {
            it.setString(1, userId.toString()); it.execute()
        }
    }

    @Test fun mathCandidateStoresRecountedMetricsAndNeverPaysTwice() {
        openReleaseFixture().use { connection ->
            connection.autoCommit = false
            try {
                // Start with the deployed baseline, including existing accounts before the upgrade.
                applyReleaseSchema(connection, ReleaseSchema.migrations.take(14))
                val a = UUID.randomUUID()
                val b = UUID.randomUUID()
                for (user in listOf(a,b)) {
                    connection.prepareStatement("INSERT INTO auth.users(id) VALUES (?)").use { it.setObject(1,user); it.executeUpdate() }
                    connection.prepareStatement("INSERT INTO mobile.profiles(id,email,name) VALUES (?,?,?)").use {
                        it.setObject(1,user); it.setString(2,"$user@example.invalid"); it.setString(3,"Player"); it.executeUpdate()
                    }
                }
                candidate(connection, 15, "V15__games_server_sync_and_rls.sql")
                candidate(connection, 16, "V16__math_round_scoring.sql")
                candidate(connection, 17, "V17__unified_game_scoring.sql")
                connection.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT count(*) FROM mobile.profiles").use { rows ->
                        assertTrue(rows.next()); assertEquals(2, rows.getInt(1))
                    }
                    stmt.executeQuery("SELECT array_agg(version ORDER BY version) = ARRAY(SELECT generate_series(1,17)) FROM mobile.schema_history").use { rows ->
                        assertTrue(rows.next()); assertTrue(rows.getBoolean(1))
                    }
                }
                actor(connection,a)
                val repository = GameSyncRepository()
                val valid = GameSessionSyncItemDto(
                    sessionId = "math_candidate_001", gameType = "MATH_SPEED", difficulty = "MEDIUM",
                    ageGroup = "JUNIORS", correctCount = 2, totalCount = 3, mistakesCount = 1,
                    durationSeconds = 9, comboPeak = 1, items = listOf(
                        GameItemTelemetryDto("4+4=?", "8", false, 3000),
                        GameItemTelemetryDto("8-3=?", "6", true, 3000),
                        GameItemTelemetryDto("5*3=?", "15", false, 3000)))
                val expected = GameScoringPolicy.evaluate(valid,0,0)
                val batch = repository.syncRounds(connection,a,listOf(valid))
                val record = batch.results.single()
                assertTrue(record.isVerified)
                assertEquals(67,record.accuracyPercent)
                assertEquals(expected.score,record.score)
                assertEquals(expected.xpEarned,record.xpEarned)
                assertEquals(expected.coinsEarned,record.coinsEarned)
                assertEquals(2,record.correctCount)
                assertEquals(1,record.mistakesCount)

                val tamperedReplay = valid.copy(correctCount=3, mistakesCount=0, comboPeak=3, durationSeconds=60)
                val replay = repository.syncRounds(connection,a,listOf(tamperedReplay))
                assertFalse(replay.results.single().newlyRecorded)
                assertEquals(record.correctCount,replay.results.single().correctCount)
                assertEquals(record.durationSeconds,replay.results.single().durationSeconds)
                assertEquals(batch.totalXp,replay.totalXp)
                assertEquals(batch.totalCoins,replay.totalCoins)

                val training = tamperedReplay.copy(sessionId="math_candidate_bad_002")
                val downgraded = repository.syncRounds(connection,a,listOf(training)).results.single()
                assertFalse(downgraded.isVerified)
                assertEquals("TRAINING",downgraded.recordType)
                assertEquals(2,downgraded.correctCount)
                assertEquals(67,downgraded.accuracyPercent)
                assertEquals(0,downgraded.coinsEarned)
                assertTrue(downgraded.xpEarned in 0..5)
                val trainingExpected = GameScoringPolicy.evaluate(training,batch.todayGameXp,1)
                assertEquals(trainingExpected.score,downgraded.score)
                assertEquals(trainingExpected.xpEarned,downgraded.xpEarned)

                val additional = (3..14).map { index -> valid.copy(
                    sessionId = "math_candidate_extra_$index", difficulty="EXPERT",
                    correctCount=10,totalCount=10,mistakesCount=0,comboPeak=10,durationSeconds=30,
                    items=(1..10).map { n -> GameItemTelemetryDto("$n+20=?", (n+20).toString(), true,3000) }) }
                val capped = repository.syncRounds(connection,a,additional)
                assertTrue(capped.results.any { it.diminishedRewardApplied })
                assertEquals(600,capped.todayGameXp)
                assertEquals(600,capped.totalXp)
                val history = requireNotNull(repository.getGameHistory(connection,a,50))
                assertEquals(14,history.totalRounds)
                assertEquals(2,history.records.single { it.sessionId==training.sessionId }.correctCount)
                actor(connection,b)
                assertEquals(0,requireNotNull(repository.getGameHistory(connection,b,50)).totalRounds)
                assertNull(repository.getGameHistory(connection,a,50))
            } finally { connection.rollback() }
        }
    }
}
