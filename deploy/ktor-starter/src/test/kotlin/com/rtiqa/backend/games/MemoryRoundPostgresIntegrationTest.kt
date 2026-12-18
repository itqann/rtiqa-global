package com.rtiqa.backend.games

import com.rtiqa.backend.database.ReleaseSchema
import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID

@Tag("postgres-integration")
class MemoryRoundPostgresIntegrationTest {
    private fun attempt(a: Int, x: String, b: Int, y: String, match: Boolean) =
        GameItemTelemetryDto("memory-v1:$a:$x", "memory-v1:$b:$y", match, 1000)

    @Test fun actualReleaseStoresValidatedMemoryMetricsAndNeverRewardsTamperedReplay() {
        // Do not silently succeed via the V14 feature-disabled path.
        assertTrue(ReleaseSchema.gameSync)
        assertEquals("V16__memory_round_scoring.sql", ReleaseSchema.migrations.last())
        openReleaseFixture().use { conn ->
            conn.autoCommit = false
            try {
                applyReleaseSchema(conn)
                val a = UUID.randomUUID()
                val b = UUID.randomUUID()
                for (id in listOf(a, b)) {
                    conn.prepareStatement("INSERT INTO auth.users(id) VALUES (?)").use {
                        it.setObject(1, id); it.executeUpdate()
                    }
                    conn.prepareStatement("INSERT INTO mobile.profiles(id,email,name) VALUES (?,?,?)").use {
                        it.setObject(1, id); it.setString(2, "$id@example.invalid")
                        it.setString(3, "Memory fixture"); it.executeUpdate()
                    }
                }
                conn.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
                fun actor(id: UUID) {
                    conn.prepareStatement("SELECT set_config('app.current_user_id',?,true)").use {
                        it.setString(1, id.toString()); it.execute()
                    }
                }
                actor(a)
                val repo = GameSyncRepository()
                val full = GameSessionSyncItemDto("memory-pg-full", "MEMORY_MATRIX", "EASY", "KIDS",
                    correctCount = 4, totalCount = 4, mistakesCount = 1, durationSeconds = 5, comboPeak = 4,
                    items = listOf(attempt(0, "sun", 2, "earth", false), attempt(0, "sun", 1, "sun", true),
                        attempt(2, "earth", 3, "earth", true), attempt(4, "tree", 5, "tree", true),
                        attempt(6, "water", 7, "water", true)))
                val first = repo.syncRounds(conn, a, listOf(full))
                val row = first.results.single()
                val expected = GameScoringPolicy.evaluate(full, 0, 0)
                assertTrue(row.isVerified)
                assertEquals(expected.score, row.score)
                assertEquals(80, row.accuracyPercent)
                assertEquals(expected.xpEarned, row.xpEarned)
                assertEquals(expected.coinsEarned, row.coinsEarned)

                val partial = full.copy(sessionId = "memory-pg-partial", correctCount = 1, comboPeak = 1,
                    durationSeconds = 30, recordType = "TRAINING", items = full.items.take(2))
                val partialBatch = repo.syncRounds(conn, a, listOf(partial))
                val practice = partialBatch.results.single()
                assertFalse(practice.isVerified)
                assertEquals(50, practice.accuracyPercent)
                assertEquals(2, practice.xpEarned)
                assertEquals(0, practice.coinsEarned)
                assertEquals(GameScoringPolicy.evaluate(partial, first.todayGameXp, 1).score, practice.score)

                val forged = full.copy(sessionId = "memory-pg-invalid", items = full.items.dropLast(1) +
                    attempt(0, "sun", 1, "sun", true))
                val invalidBatch = repo.syncRounds(conn, a, listOf(forged))
                val invalid = invalidBatch.results.single()
                assertFalse(invalid.isVerified)
                assertEquals(0, invalid.correctCount)
                assertEquals(0, invalid.score)
                assertEquals(0, invalid.xpEarned)
                assertEquals(partialBatch.totalXp, invalidBatch.totalXp)
                assertEquals(partialBatch.totalCoins, invalidBatch.totalCoins)

                val changedReplay = full.copy(correctCount = 0, mistakesCount = 0, comboPeak = 0,
                    items = emptyList(), difficulty = "EXPERT", totalCount = 10)
                val replay = repo.syncRounds(conn, a, listOf(changedReplay))
                val ack = replay.results.single()
                assertFalse(ack.newlyRecorded)
                assertEquals("EASY", ack.difficulty)
                assertEquals(4, ack.correctCount)
                assertEquals(4, ack.totalCount)
                assertEquals(1, ack.mistakesCount)
                assertEquals(invalidBatch.totalXp, replay.totalXp)
                val history = checkNotNull(repo.getGameHistory(conn, a))
                assertEquals(3, history.totalRounds)
                assertEquals(0, history.records.single { it.sessionId == forged.sessionId }.correctCount)
                assertEquals(50, history.records.single { it.sessionId == partial.sessionId }.accuracyPercent)
                actor(b)
                assertTrue(checkNotNull(repo.getGameHistory(conn, b)).records.isEmpty())
                assertNull(repo.getGameHistory(conn, a))
            } finally {
                conn.rollback()
            }
        }
    }
}
