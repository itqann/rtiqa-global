package com.rtiqa.backend.database

import java.sql.Connection
import java.sql.SQLException
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Isolated PostgreSQL only. Managed Auth tables are fixtures, never production. */
@Tag("postgres-integration")
class GoogleAuthPostgresTest {
    private fun Connection.sql(text: String) { createStatement().use { it.execute(text) } }

    private fun <T> Connection.asRole(role: String, block: () -> T): T {
        require(role in setOf("rtiqa_runtime", "supabase_auth_admin"))
        sql("SET LOCAL ROLE $role")
        return try { block() } finally { sql("RESET ROLE") }
    }

    private fun Connection.bool(sql: String, vararg args: Any): Boolean =
        prepareStatement(sql).use { stmt ->
            args.forEachIndexed { index, value -> stmt.setObject(index + 1, value) }
            stmt.executeQuery().use { it.next() && it.getBoolean(1) }
        }

    private fun Connection.user(id: UUID, email: String, provider: String, subject: String) {
        prepareStatement("INSERT INTO auth.users(id,email) VALUES (?,?)").use {
            it.setObject(1,id); it.setString(2,email); it.executeUpdate()
        }
        identity(id,provider,subject)
    }

    private fun Connection.identity(id: UUID, provider: String, subject: String) {
        prepareStatement("INSERT INTO auth.identities(user_id,provider,provider_id) VALUES (?,?,?)").use {
            it.setObject(1,id); it.setString(2,provider); it.setString(3,subject); it.executeUpdate()
        }
    }

    private fun Connection.hook(id: UUID, sid: UUID, email: String, method: String, amr: String = method) =
        asRole("supabase_auth_admin") {
            val event = """{"user_id":"$id","authentication_method":"$method","claims":{"sub":"$id","session_id":"$sid","email":"$email","amr":[{"method":"$amr"}]}}"""
            prepareStatement("SELECT rtiqa_google_auth.access_token_hook(?::jsonb)::text").use {
                it.setString(1,event)
                it.executeQuery().use { rows -> check(rows.next()); Json.parseToJsonElement(rows.getString(1)).jsonObject }
            }
        }

    @Test fun challengeIsSingleUseAndHookRejectsUnapprovedAndWrongAccountGrants() {
        openReleaseFixture().use { conn ->
            conn.autoCommit = false
            try {
                applyReleaseSchema(conn)
                conn.sql("""
                    DO $$ BEGIN
                      IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF;
                      IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF;
                      IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='service_role') THEN CREATE ROLE service_role; END IF;
                      IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='supabase_auth_admin') THEN CREATE ROLE supabase_auth_admin; END IF;
                    END $$;
                    ALTER TABLE auth.users ADD COLUMN email text, ADD COLUMN created_at timestamptz DEFAULT clock_timestamp();
                    CREATE TABLE auth.identities(user_id uuid,provider text,provider_id text,UNIQUE(provider,provider_id));
                    GRANT USAGE ON SCHEMA auth TO supabase_auth_admin;
                    GRANT SELECT ON auth.users,auth.identities,auth.sessions TO supabase_auth_admin;
                """.trimIndent())
                conn.sql(checkNotNull(javaClass.getResourceAsStream("/db/google-auth/V1__google_auth_boundary.sql"))
                    .bufferedReader().use { it.readText() })
                // Execute the real migration, then assert the complete catalog, not text fragments.
                assertTrue(conn.bool("""
                    SELECT array_agg(relname::text ORDER BY relname) =
                        ARRAY['challenges','configuration','permits','sessions']
                    AND bool_and(relrowsecurity)
                    FROM pg_class WHERE relnamespace='rtiqa_google_auth'::regnamespace AND relkind='r'
                """.trimIndent()))
                assertTrue(conn.bool("""
                    SELECT array_agg(proname::text ORDER BY proname) =
                        ARRAY['access_token_hook','consume_challenge','discard_exchange','issue_challenge',
                              'prepare_exchange','ready_configuration']
                    FROM pg_proc WHERE pronamespace='rtiqa_google_auth'::regnamespace
                """.trimIndent()))
                assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                assertFalse(conn.bool("SELECT has_table_privilege('rtiqa_runtime','rtiqa_google_auth.configuration','INSERT')"))
                assertFalse(conn.bool("SELECT has_column_privilege('supabase_auth_admin','rtiqa_google_auth.configuration','web_client_id','UPDATE')"))
                val badClientArrays = listOf(
                    "ARRAY[]::text[]",
                    "ARRAY['1234-web.apps.googleusercontent.com']",
                    "ARRAY['1234-android.apps.googleusercontent.com',NULL]",
                    "ARRAY['invalid-client']",
                    "ARRAY['1234-one.apps.googleusercontent.com,1234-two.apps.googleusercontent.com']"
                )
                for (array in badClientArrays) {
                    val savepoint = conn.setSavepoint()
                    try {
                        val error = assertThrows(SQLException::class.java) {
                            conn.sql("INSERT INTO rtiqa_google_auth.configuration(web_client_id,android_client_ids) " +
                                "VALUES('1234-web.apps.googleusercontent.com',$array)")
                        }
                        assertEquals("23514", error.sqlState, array)
                    } finally { conn.rollback(savepoint); conn.releaseSavepoint(savepoint) }
                }
                conn.sql("""
                    INSERT INTO rtiqa_google_auth.configuration(web_client_id,android_client_ids)
                    VALUES('1234-web.apps.googleusercontent.com',ARRAY['1234-android.apps.googleusercontent.com'])
                """.trimIndent())
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                val digest = "ab".repeat(32)
                val now = System.currentTimeMillis()/1000
                conn.asRole("rtiqa_runtime") {
                    assertTrue(conn.bool("SELECT rtiqa_google_auth.issue_challenge(?,?)",digest,now+300))
                    assertFalse(conn.bool("SELECT rtiqa_google_auth.issue_challenge(?,?)",digest,now+300))
                    assertTrue(conn.bool("SELECT rtiqa_google_auth.consume_challenge(?)",digest))
                    assertFalse(conn.bool("SELECT rtiqa_google_auth.consume_challenge(?)",digest))
                    assertFalse(conn.bool("SELECT rtiqa_google_auth.issue_challenge(?,?)",digest,now-1))
                }
                assertFalse(conn.bool("SELECT has_schema_privilege('authenticated','rtiqa_google_auth','USAGE')"))
                assertFalse(conn.bool("SELECT has_table_privilege('rtiqa_runtime','rtiqa_google_auth.permits','SELECT')"))
                assertFalse(conn.bool("SELECT has_function_privilege('anon','rtiqa_google_auth.access_token_hook(jsonb)','EXECUTE')"))

                val uid = UUID.randomUUID()
                val sid = UUID.randomUUID()
                val email = "member@gmail.com"
                conn.user(uid,email,"email",uid.toString())
                assertTrue(conn.hook(uid,sid,email,"password").containsKey("claims"))
                conn.asRole("rtiqa_runtime") {
                    assertTrue(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration() WHERE web_client_id=?)",
                        "1234-web.apps.googleusercontent.com"))
                }
                conn.sql("GRANT USAGE ON SCHEMA rtiqa_google_auth TO authenticated")
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                conn.sql("REVOKE USAGE ON SCHEMA rtiqa_google_auth FROM authenticated")
                conn.sql("ALTER TABLE rtiqa_google_auth.configuration DISABLE ROW LEVEL SECURITY")
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                conn.sql("ALTER TABLE rtiqa_google_auth.configuration ENABLE ROW LEVEL SECURITY")
                conn.sql("REVOKE EXECUTE ON FUNCTION rtiqa_google_auth.access_token_hook(jsonb) FROM supabase_auth_admin")
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                conn.sql("GRANT EXECUTE ON FUNCTION rtiqa_google_auth.access_token_hook(jsonb) TO supabase_auth_admin")
                conn.sql("REVOKE UPDATE(hook_observed_at) ON rtiqa_google_auth.configuration FROM supabase_auth_admin")
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                conn.sql("GRANT UPDATE(hook_observed_at) ON rtiqa_google_auth.configuration TO supabase_auth_admin")
                conn.sql("UPDATE rtiqa_google_auth.configuration SET hook_observed_at=NULL")
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                assertTrue(conn.hook(uid,sid,email,"password").containsKey("claims"))
                conn.asRole("rtiqa_runtime") {
                    assertTrue(conn.bool("SELECT EXISTS(SELECT FROM rtiqa_google_auth.ready_configuration())"))
                }
                assertTrue(conn.hook(uid,sid,email,"oauth").containsKey("error"))
                conn.asRole("rtiqa_runtime") {
                    assertTrue(conn.bool("SELECT rtiqa_google_auth.prepare_exchange(?,?,?)","google-member",email,digest))
                    assertFalse(conn.bool("SELECT rtiqa_google_auth.prepare_exchange(?,?,?)","google-member",email,digest))
                }
                conn.identity(uid,"google","google-member")
                val stranger = UUID.randomUUID()
                conn.user(stranger,"other@gmail.com","google","other-subject")
                assertTrue(conn.hook(stranger,UUID.randomUUID(),email,"oauth").containsKey("error"))
                val claims = conn.hook(uid,sid,email,"oauth").getValue("claims").jsonObject
                assertEquals(digest, claims.getValue("rtiqa_google_session").jsonPrimitive.content)
                assertTrue(conn.hook(uid,UUID.randomUUID(),email,"oauth").containsKey("error"))
                val renewed = conn.hook(uid,sid,email,"token_refresh","oauth").getValue("claims").jsonObject
                assertEquals(digest,renewed.getValue("rtiqa_google_session").jsonPrimitive.content)
                assertTrue(conn.hook(uid,UUID.randomUUID(),email,"token_refresh","oauth").containsKey("error"))

                val school = UUID.randomUUID()
                conn.user(school,"pupil@school.example","email",school.toString())
                conn.asRole("rtiqa_runtime") {
                    assertFalse(conn.bool("SELECT rtiqa_google_auth.prepare_exchange(?,?,?)",
                        "new-school-subject","pupil@school.example","cd".repeat(32)))
                    // A successful Google grant still enters the existing child-safe profile path.
                    conn.prepareStatement("SELECT set_config('app.current_user_id',?,true)").use {
                        it.setString(1,uid.toString()); it.execute()
                    }
                    conn.prepareStatement("INSERT INTO mobile.profiles(id,email,name) VALUES (?,?,?)").use {
                        it.setObject(1,uid); it.setString(2,email); it.setString(3,"Learner"); it.executeUpdate()
                    }
                    conn.prepareStatement("INSERT INTO mobile.user_child_safety(user_id) VALUES (?)").use {
                        it.setObject(1,uid); it.executeUpdate()
                    }
                    conn.createStatement().use { stmt ->
                        stmt.executeQuery("SELECT is_child_mode,parent_consent_verified,content_filter_level FROM mobile.effective_safety").use {
                            assertTrue(it.next()); assertTrue(it.getBoolean(1)); assertFalse(it.getBoolean(2)); assertEquals("STRICT",it.getString(3))
                        }
                    }
                }
            } finally { conn.rollback() }
        }
    }
}
