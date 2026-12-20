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
        assertTrue("V17__unified_game_scoring.sql" in ReleaseSchema.migrations)
        assertTrue("MEMORY_MATRIX" in ReleaseSchema.supportedGames)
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
                // Four pairs, three misses, 22 seconds and a peak streak of two.
                val sample = full.copy(sessionId = "memory-seven-tries", mistakesCount = 3,
                    durationSeconds = 22, comboPeak = 2, items = listOf(
                        attempt(0, "sun", 2, "earth", false).copy(responseTimeMs = 4000),
                        attempt(0, "sun", 1, "sun", true).copy(responseTimeMs = 3000),
                        attempt(2, "earth", 3, "earth", true).copy(responseTimeMs = 3000),
                        attempt(4, "tree", 6, "water", false).copy(responseTimeMs = 3000),
                        attempt(4, "tree", 6, "water", false).copy(responseTimeMs = 3000),
                        attempt(4, "tree", 5, "tree", true).copy(responseTimeMs = 3000),
                        attempt(6, "water", 7, "water", true).copy(responseTimeMs = 3000)))
                val actual = repo.syncRounds(conn, a, listOf(sample)).results.single()
                assertTrue(actual.isVerified)
                assertEquals(57, actual.accuracyPercent)
                assertEquals(861, actual.score)
                assertEquals(41, actual.xpEarned)
                assertEquals(5, actual.coinsEarned)
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("""
                        SELECT is_verified, record_type, coins_earned FROM mobile.record_verified_game_session(
                            'memory-practice', 'MEMORY_MATRIX', 'EASY', 'KIDS', 1, 4, 1, 12, 1, now(), true, 'TRAINING')
                    """.trimIndent()).use { rows ->
                        assertTrue(rows.next())
                        assertFalse(rows.getBoolean("is_verified"))
                        assertEquals("TRAINING", rows.getString("record_type"))
                        assertEquals(0, rows.getInt("coins_earned"))
                    }
                }
                // Exact halves must round up in both Kotlin and the database.
                val miss = attempt(0, "sun", 2, "earth", false)
                val fourPairs = full.items.drop(1)
                val scoreTie = full.copy(sessionId = "memory-half-score", mistakesCount = 44, durationSeconds = 48,
                    items = List(44) { miss } + fourPairs)
                val xpTie = full.copy(sessionId = "memory-half-xp", difficulty = "MEDIUM",
                    totalCount = 6, correctCount = 6, mistakesCount = 15, durationSeconds = 21, comboPeak = 6,
                    items = List(15) { miss } + fourPairs + listOf(
                        attempt(8, "bee", 9, "bee", true), attempt(10, "book", 11, "book", true)))
                val partialTie = full.copy(sessionId = "memory-half-practice", recordType = "TRAINING",
                    correctCount = 1, mistakesCount = 2, durationSeconds = 3, comboPeak = 1,
                    items = listOf(miss, miss, fourPairs.first()))
                val ties = repo.syncRounds(conn, a, listOf(scoreTie, xpTie, partialTie)).results
                assertEquals(818, GameScoringPolicy.evaluate(scoreTie, 0, 0).score)
                assertEquals(818, ties[0].score)
                assertEquals(107, GameScoringPolicy.evaluate(xpTie, 0, 0).xpEarned)
                assertEquals(107, ties[1].xpEarned)
                assertEquals(226, ties[2].score)
                assertFalse(ties[2].isVerified)
                actor(b)
                assertTrue(checkNotNull(repo.getGameHistory(conn, b)).records.isEmpty())
                assertNull(repo.getGameHistory(conn, a))
            } finally {
                conn.rollback()
            }
        }
    }
}
