package com.rtiqa.backend.tournaments

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.UUID

@Tag("postgres-integration")
class TournamentPostgresIntegrationTest {
    @Test
    fun migratedPostgresPersistsScoresAndRejectsReplay() {
        // Intentionally restricted to a local disposable database with test-only credentials.
        // Never read production database configuration for this test.
        DriverManager.getConnection(
            "jdbc:postgresql://127.0.0.1:5432/rtiqa_integration",
            "rtiqa_test",
            "rtiqa_test"
        ).use { connection ->
            assertEquals("PostgreSQL", connection.metaData.databaseProductName)
            assertEquals("rtiqa_integration", connection.catalog)
            connection.autoCommit = false
            try {
                connection.createStatement().use { statement ->
                    // Minimal stand-in for the external Supabase identity schema, not its auth service.
                    // CREATE without IF NOT EXISTS ensures a nonempty identity fixture fails closed.
                    statement.execute("CREATE SCHEMA auth")
                    statement.execute("CREATE TABLE auth.users (id UUID PRIMARY KEY)")
                    val migrations = listOf(
                        "V1__initial_schema.sql",
                        "V2__gradebook_foundation.sql",
                        "V3__class_teacher_assignments.sql",
                        "V4__global_user_sync_and_child_protection.sql",
                        "V5__global_tournaments_and_competitions.sql"
                    )
                    for (migration in migrations) {
                        val resource = checkNotNull(javaClass.getResourceAsStream("/db/migration/$migration")) {
                            "Missing migration: $migration"
                        }
                        statement.execute(resource.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    }
                }

                val userId = UUID.randomUUID()
                val tournamentId = UUID.fromString("00000000-0000-0000-0001-000000000001")
                connection.prepareStatement("INSERT INTO auth.users (id) VALUES (?)").use {
                    it.setObject(1, userId)
                    assertEquals(1, it.executeUpdate())
                }
                connection.prepareStatement("INSERT INTO profiles (id, email, name) VALUES (?, ?, ?)").use {
                    it.setObject(1, userId)
                    it.setString(2, "integration@example.invalid")
                    it.setString(3, "Private test learner")
                    assertEquals(1, it.executeUpdate())
                }
                connection.prepareStatement("INSERT INTO user_child_safety (user_id, is_child_mode) VALUES (?, TRUE)").use {
                    it.setObject(1, userId)
                    assertEquals(1, it.executeUpdate())
                }

                val repository = TournamentRepository()
                assertTrue(repository.getTournaments(connection, null, "GLOBAL", "MATH", "ACTIVE").any { it.id == tournamentId.toString() })
                assertEquals(5, repository.getTournamentQuestions(connection, tournamentId).size)
                assertTrue(repository.registerUser(connection, tournamentId, userId).success)
                assertTrue(repository.registerUser(connection, tournamentId, userId).success)
                val request = TournamentSubmitRequestDto(
                    answers = mapOf(
                        "00000000-0000-0000-0002-000000000001" to 1,
                        "00000000-0000-0000-0002-000000000002" to 1
                    ),
                    timeTakenSeconds = 60
                )
                val result = repository.submitTournamentAnswers(connection, tournamentId, userId, request)
                assertTrue(result.success)
                assertEquals(40, result.score)
                assertEquals(2, result.correctCount)
                assertEquals(300, result.xpEarned)
                assertFalse(repository.submitTournamentAnswers(connection, tournamentId, userId, request).success)

                val leaderboard = repository.getLeaderboard(connection, tournamentId, userId)
                val entry = checkNotNull(leaderboard.currentUserEntry)
                assertTrue(entry.isChildMasked)
                assertFalse(entry.displayName.contains("Private test learner"))
                assertEquals(40, entry.score)

                connection.prepareStatement("SELECT level_xp FROM profiles WHERE id = ?").use {
                    it.setObject(1, userId)
                    it.executeQuery().use { rows ->
                        assertTrue(rows.next())
                        assertEquals(300, rows.getInt(1))
                    }
                }
                connection.prepareStatement(
                    "SELECT COUNT(*) FROM tournament_answers a JOIN tournament_participants p ON a.participant_id = p.id WHERE p.user_id = ? AND p.tournament_id = ?"
                ).use {
                    it.setObject(1, userId)
                    it.setObject(2, tournamentId)
                    it.executeQuery().use { rows ->
                        assertTrue(rows.next())
                        assertEquals(2, rows.getInt(1))
                    }
                }
            } finally {
                connection.rollback()
            }
        }
    }
}
