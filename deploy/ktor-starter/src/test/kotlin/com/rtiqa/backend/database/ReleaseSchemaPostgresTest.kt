package com.rtiqa.backend.database

import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

internal fun openReleaseFixture(): Connection = DriverManager.getConnection(
    "jdbc:postgresql://127.0.0.1:5432/rtiqa_integration",
    "rtiqa_test",
    "rtiqa_test"
)

internal fun applyReleaseSchema(connection: Connection, migrations: List<String> = ReleaseSchema.migrations) {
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

        for ((index, file) in migrations.withIndex()) {
            val version = index + 1
            val sql = checkNotNull(ReleaseSchema::class.java.getResourceAsStream("/db/migration/$file")) {
                "Missing migration: $file"
            }.bufferedReader(Charsets.UTF_8).use { it.readText() }
            try {
                statement.execute(sql)
                statement.execute(
                    "INSERT INTO mobile.schema_history(version, filename, sha256) VALUES ($version, '$file', 'test')"
                )
            } catch (failure: SQLException) {
                // This fixture uses only local synthetic data. Preserve the exact failing
                // migration and PostgreSQL error so a shared setup failure is diagnosable.
                throw IllegalStateException("Release fixture failed at $file (SQLSTATE ${failure.sqlState})", failure)
            }
        }
    }
}

@Tag("postgres-integration")
class ReleaseSchemaPostgresTest {
    @Test fun readinessRequiresExactReleaseRuntimeSessionChecksAndRls() {
        openReleaseFixture().use { connection ->
            connection.autoCommit = false
            try {
                applyReleaseSchema(connection)
                fun probe(change: String? = null): Boolean {
                    val sp = connection.setSavepoint()
                    try {
                        connection.createStatement().use { stmt ->
                            if (change != null) stmt.execute(change)
                            stmt.execute("SET LOCAL SESSION AUTHORIZATION rtiqa_runtime")
                        }
                        return try { ReleaseSchema.ready(connection) } catch (_: SQLException) { false }
                    } finally {
                        connection.rollback(sp)
                    }
                }
                assertFalse(ReleaseSchema.ready(connection), "The database owner must never pass readiness")
                assertTrue(probe())
                for (change in listOf(
                    "DELETE FROM mobile.schema_history WHERE version=11",
                    "INSERT INTO mobile.schema_history(version,filename,sha256) VALUES(999,'extra','test')",
                    "ALTER TABLE mobile.profiles DISABLE ROW LEVEL SECURITY",
                    "GRANT CREATE ON SCHEMA mobile TO rtiqa_runtime",
                    "GRANT UPDATE(level_xp) ON mobile.profiles TO rtiqa_runtime",
                    "REVOKE EXECUTE ON FUNCTION mobile.live_session(uuid) FROM rtiqa_runtime",
                    "REVOKE SELECT ON mobile.effective_safety FROM rtiqa_runtime",
                    "REVOKE UPDATE(fraction) ON mobile.progress_records FROM rtiqa_runtime"
                )) assertFalse(probe(change), change)
                if (!ReleaseSchema.gameSync) {
                    assertNull(javaClass.getResource("/db/migration/V15__games_server_sync_and_rls.sql"))
                    assertFalse(probe("GRANT SELECT ON mobile.user_game_records TO rtiqa_runtime"))
                } else {
                    assertFalse(probe("GRANT UPDATE(coins) ON mobile.profiles TO rtiqa_runtime"))
                    assertFalse(probe("GRANT INSERT ON mobile.user_game_records TO rtiqa_runtime"))
                    assertFalse(probe("REVOKE EXECUTE ON FUNCTION mobile.record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text) FROM rtiqa_runtime"))
                    assertFalse(probe("GRANT DELETE ON mobile.user_game_records TO rtiqa_runtime"))
                    assertFalse(probe("GRANT EXECUTE ON FUNCTION mobile.record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text) TO PUBLIC"))
                }
                assertTrue(probe())
            } finally {
                connection.rollback()
            }
        }
    }
}
