package com.rtiqa.backend.tournaments

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.util.UUID

@Tag("postgres-integration")
class LogicCupPostgresTest {
    private val path = "/api/v1/logic-cup"
    private val adult = UUID.randomUUID()
    private val child = UUID.randomUUID()
    private val unverified = UUID.randomUUID()
    private val otherAdult = UUID.randomUUID()

    @Test
    fun learnerResumesOneAttemptAndReceivesPrivateVerifiedResultAndAnonymousStanding() {
        openReleaseFixture().use { connection ->
            connection.autoCommit = false
            try {
                applyReleaseSchema(connection)
                seedProfiles(connection)
                connection.createStatement().use { statement ->
                    statement.executeQuery("""
                        SELECT count(*) FROM tournament_questions
                        WHERE tournament_id = (SELECT id FROM tournaments WHERE slug = 'logic-cup')
                    """).use { rows ->
                        assertTrue(rows.next())
                        assertEquals(0, rows.getInt(1))
                    }
                }
                connection.sql("""
                    INSERT INTO tournament_questions (
                        tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, points
                    )
                    SELECT t.id, n, 'اختبار ' || n, 'Fixture ' || n,
                        '["اختبار أ","اختبار ب","اختبار ج","اختبار د"]',
                        '["fixture A","fixture B","fixture C","fixture D"]', 2, 10
                    FROM tournaments t CROSS JOIN generate_series(1, 10) n WHERE t.slug = 'logic-cup'
                """)
                val question = connection.createStatement().use {
                    it.executeQuery("SELECT id FROM tournament_questions WHERE question_index = 1").use { rows ->
                        assertTrue(rows.next())
                        rows.getString(1)
                    }
                }
                testApplication {
                    application { cupModule(connection) }
                    suspend fun state(user: UUID? = null): JsonObject {
                        val response = client.get(path) { if (user != null) bearerAuth(user.toString()) }
                        assertEquals(HttpStatusCode.OK, response.status)
                        assertEquals("no-store", response.headers["Cache-Control"])
                        return Json.parseToJsonElement(response.bodyAsText()).jsonObject
                    }
                    suspend fun action(name: String, user: UUID, body: String? = null): String {
                        val response = client.post("$path/$name") {
                            bearerAuth(user.toString())
                            if (body != null) {
                                contentType(ContentType.Application.Json)
                                setBody(body)
                            }
                        }
                        assertEquals(HttpStatusCode.OK, response.status)
                        return Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("status").jsonPrimitive.content
                    }

                    assertEquals("UNAVAILABLE", state().getValue("status").jsonPrimitive.content)
                    assertEquals(HttpStatusCode.Unauthorized, client.post("$path/register").status)
                    connection.sql("""
                        UPDATE tournaments SET status = 'UPCOMING', start_time = clock_timestamp() + interval '1 day',
                            end_time = clock_timestamp() + interval '2 days' WHERE slug = 'logic-cup'
                    """)
                    assertEquals("UPCOMING", state().getValue("status").jsonPrimitive.content)
                    assertEquals("CONSENT_REQUIRED", action("register", unverified))
                    assertEquals("OK", action("register", child))
                    assertEquals("OK", action("register", child))
                    assertEquals("NOT_STARTED", action("start", child))
                    assertNull(state(child)["questions"])

                    connection.sql("""
                        UPDATE tournaments SET start_time = clock_timestamp() - interval '1 minute',
                            end_time = clock_timestamp() + interval '1 hour' WHERE slug = 'logic-cup'
                    """)
                    assertEquals("NOT_REGISTERED", action("start", adult))
                    assertEquals("NOT_STARTED", action("submit", child, """{"$question":2}"""))
                    assertEquals("OK", action("start", child))
                    val attempt = state(child)
                    val questions = attempt.getValue("questions").jsonArray
                    assertEquals(10, questions.size)
                    assertTrue(questions.all { it.jsonObject.keys == setOf(
                        "id", "tournamentId", "questionIndex", "promptAr", "promptEn", "optionsAr", "optionsEn", "points"
                    ) })
                    assertNull(state(adult)["questions"])
                    assertNull(state()["questions"])
                    assertEquals("OK", action("start", child))
                    assertEquals(attempt["deadline"], state(child)["deadline"])
                    assertEquals("INVALID", action("submit", child, """{"$question":100}"""))
                    assertEquals("INVALID", action("submit", child, """{"${UUID.randomUUID()}":2}"""))

                    connection.sql("UPDATE safety_reviews SET revoked_at = now() WHERE subject_id = '$child'")
                    assertEquals("CONSENT_REQUIRED", action("submit", child, """{"$question":2}"""))
                    assertNull(state(child)["questions"])
                    connection.sql("UPDATE safety_reviews SET revoked_at = NULL WHERE subject_id = '$child'")

                    assertEquals("OK", action("submit", child, """{"$question":2}"""))
                    assertEquals("OK", action("submit", child, """{"$question":0}"""))
                    assertEquals("SUBMITTED", state(child).getValue("participantStatus").jsonPrimitive.content)
                    assertEquals(JsonNull, state(child)["score"])
                    assertEquals(0, state()["leaderboard"]?.jsonArray?.size)
                    assertNull(state(child)["questions"])
                    assertEquals("OK", action("register", adult))
                    assertEquals("OK", action("start", adult))
                    assertEquals("OK", action("submit", adult, """{"$question":2}"""))
                    assertEquals("OK", action("register", otherAdult))
                    assertEquals("OK", action("start", otherAdult))
                    connection.sql("UPDATE tournament_participants SET attempt_deadline = clock_timestamp() - interval '1 second' WHERE user_id = '$otherAdult'")
                    assertEquals("EXPIRED", action("submit", otherAdult, """{"$question":2}"""))
                    assertEquals("EXPIRED", state(otherAdult).getValue("participantStatus").jsonPrimitive.content)

                    connection.sql("UPDATE tournaments SET end_time = clock_timestamp() - interval '1 second' WHERE slug = 'logic-cup'")
                    val complete = state(child)
                    assertEquals("COMPLETED", complete.getValue("status").jsonPrimitive.content)
                    assertEquals("OK", action("register", child))
                    assertEquals(10, complete.getValue("score").jsonPrimitive.int)
                    assertEquals(1, complete.getValue("correctCount").jsonPrimitive.int)
                    assertEquals(1, complete.getValue("rank").jsonPrimitive.int)
                    assertNotEquals(JsonNull, complete["submittedAt"])
                    val board = complete.getValue("leaderboard").jsonArray
                    assertEquals(listOf(1, 1), board.map { it.jsonObject.getValue("rank").jsonPrimitive.int })
                    assertEquals(1, board.count { it.jsonObject.getValue("isCurrentUser").jsonPrimitive.boolean })
                    assertTrue(board.all { it.jsonObject.keys == setOf("rank", "number", "score", "isCurrentUser") })
                    assertFalse(board.toString().contains(child.toString()))
                    assertEquals("OK", action("submit", child, """{"$question":0}"""))
                    assertEquals(complete["leaderboard"], state(child)["leaderboard"])
                    assertEquals(JsonNull, state()["score"])
                }
            } finally {
                connection.rollback()
            }
        }
    }

    private fun Application.cupModule(connection: Connection) {
        install(ContentNegotiation) { json() }
        install(Authentication) {
            provider("auth-jwt") {
                authenticate { context ->
                    context.call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")?.let { subject ->
                        val jwt = JWT.create().withSubject(subject).sign(Algorithm.none())
                        context.principal(JWTPrincipal(JWT.decode(jwt)))
                    }
                }
            }
        }
        routing {
            logicCupRoutes { user, block ->
                connection.sql("SET LOCAL ROLE rtiqa_runtime")
                connection.sql("SET LOCAL app.current_user_id = '${user?.toString().orEmpty()}'")
                try {
                    block(connection)
                } finally {
                    connection.sql("RESET ROLE")
                }
            }
        }
    }

    private fun seedProfiles(connection: Connection) {
        for (user in listOf(adult, child, unverified, otherAdult)) {
            connection.sql("INSERT INTO auth.users(id) VALUES ('$user')")
            connection.sql("INSERT INTO profiles(id,email,name) VALUES ('$user','$user@example.invalid','Private name')")
        }
        for (user in listOf(adult, otherAdult)) {
            connection.sql("""
                INSERT INTO safety_reviews (subject_id, kind, evidence_ref, policy_version, expires_at)
                VALUES ('$user', 'ADULT', gen_random_uuid(), 'v1', now() + interval '1 day')
            """)
        }
        connection.sql("""
            INSERT INTO safety_reviews (subject_id, kind, guardian_id, evidence_ref, policy_version, expires_at)
            VALUES ('$child', 'GUARDIAN', '$adult', gen_random_uuid(), 'v1', now() + interval '1 day')
        """)
    }

    private fun Connection.sql(sql: String) = createStatement().use { it.execute(sql) }
}
