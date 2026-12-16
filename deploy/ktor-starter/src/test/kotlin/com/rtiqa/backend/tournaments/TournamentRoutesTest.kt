package com.rtiqa.backend.tournaments

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

class TournamentRoutesTest {

    private lateinit var connection: Connection
    private val repository = TournamentRepository()

    private val seedTournamentId = "00000000-0000-0000-0001-000000000001"
    private val seedQuestion1Id = "00000000-0000-0000-0002-000000000001"
    private val seedQuestion2Id = "00000000-0000-0000-0002-000000000002"

    @BeforeEach
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:h2:mem:tourn_${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
        connection.createStatement().use { stmt ->
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS profiles (
                    id UUID PRIMARY KEY,
                    email VARCHAR(255) NOT NULL,
                    name VARCHAR(255) NOT NULL,
                    avatar_url VARCHAR(255),
                    level_xp INT NOT NULL DEFAULT 0,
                    streak_days INT NOT NULL DEFAULT 0,
                    is_offline_mode_enabled BOOLEAN NOT NULL DEFAULT TRUE,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS user_child_safety (
                    user_id UUID PRIMARY KEY,
                    is_child_mode BOOLEAN NOT NULL DEFAULT FALSE,
                    parent_consent_verified BOOLEAN NOT NULL DEFAULT FALSE,
                    max_daily_minutes INT NOT NULL DEFAULT 60,
                    content_filter_level VARCHAR(50) NOT NULL DEFAULT 'STRICT',
                    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournaments (
                    id UUID PRIMARY KEY,
                    slug VARCHAR(100) UNIQUE NOT NULL,
                    title_ar VARCHAR(255) NOT NULL,
                    title_en VARCHAR(255) NOT NULL,
                    description_ar VARCHAR(1000) NOT NULL,
                    description_en VARCHAR(1000) NOT NULL,
                    scope VARCHAR(50) NOT NULL DEFAULT 'GLOBAL',
                    category VARCHAR(50) NOT NULL DEFAULT 'MATH',
                    age_group VARCHAR(50) NOT NULL DEFAULT 'ALL',
                    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
                    start_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    end_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    duration_minutes INT NOT NULL DEFAULT 15,
                    total_questions INT NOT NULL DEFAULT 5,
                    reward_xp INT NOT NULL DEFAULT 500,
                    reward_coins INT NOT NULL DEFAULT 50,
                    badge_id VARCHAR(100) DEFAULT 'badge_tournament_champion',
                    requires_parent_consent BOOLEAN NOT NULL DEFAULT FALSE,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_questions (
                    id UUID PRIMARY KEY,
                    tournament_id UUID NOT NULL,
                    question_index INT NOT NULL,
                    prompt_ar VARCHAR(1000) NOT NULL,
                    prompt_en VARCHAR(1000) NOT NULL,
                    options_ar VARCHAR(1000) NOT NULL,
                    options_en VARCHAR(1000) NOT NULL,
                    correct_option_index INT NOT NULL,
                    explanation_ar VARCHAR(1000),
                    explanation_en VARCHAR(1000),
                    points INT NOT NULL DEFAULT 20
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_participants (
                    id UUID PRIMARY KEY,
                    tournament_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    registered_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    status VARCHAR(50) NOT NULL DEFAULT 'REGISTERED',
                    start_time TIMESTAMP,
                    end_time TIMESTAMP,
                    score INT NOT NULL DEFAULT 0,
                    correct_answers INT NOT NULL DEFAULT 0,
                    time_taken_seconds INT NOT NULL DEFAULT 0,
                    leaderboard_rank INT,
                    is_reward_claimed BOOLEAN NOT NULL DEFAULT FALSE,
                    certificate_id VARCHAR(100)
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_answers (
                    tournament_id UUID NOT NULL,
                    id UUID PRIMARY KEY,
                    participant_id UUID NOT NULL,
                    question_id UUID NOT NULL,
                    selected_option_index INT NOT NULL,
                    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
                    points_awarded INT NOT NULL DEFAULT 0,
                    answered_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_stages (
                    id UUID PRIMARY KEY,
                    tournament_id UUID NOT NULL,
                    stage_name VARCHAR(50) NOT NULL,
                    stage_index INT NOT NULL,
                    start_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    end_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    passing_score INT NOT NULL DEFAULT 40,
                    max_qualifiers INT NOT NULL DEFAULT 32,
                    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE'
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_teams (
                    id UUID PRIMARY KEY,
                    tournament_id UUID NOT NULL,
                    team_name VARCHAR(150) NOT NULL,
                    captain_user_id UUID NOT NULL,
                    status VARCHAR(50) NOT NULL DEFAULT 'REGISTERED',
                    team_score INT NOT NULL DEFAULT 0,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_team_members (
                    id UUID PRIMARY KEY,
                    team_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    status VARCHAR(50) NOT NULL DEFAULT 'ACCEPTED',
                    joined_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
            """.trimIndent())

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS tournament_appeals (
                    id UUID PRIMARY KEY,
                    tournament_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    question_id UUID,
                    reason VARCHAR(1000) NOT NULL,
                    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
                    adjusted_points INT NOT NULL DEFAULT 0,
                    reviewer_notes VARCHAR(1000),
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    resolved_at TIMESTAMP
                );
            """.trimIndent())

            // Seed tournament
            stmt.execute("""

                INSERT INTO tournaments (
                    id, slug, title_ar, title_en, description_ar, description_en, scope, category, age_group, status, duration_minutes, total_questions, reward_xp, reward_coins, badge_id
                ) VALUES (
                    '$seedTournamentId',
                    'global-math-olympiad-2026',
                    'أولمبياد رتقاء العالمي للرياضيات الذهنية 2026',
                    'Rtiqa Global Mental Math Olympiad 2026',
                    'منافسة دولية كبرى في الحساب الذهني وسرعة البديهة والأنماط الرقمية للمتعلمين حول العالم.',
                    'Premier international championship in mental math speed, numerical agility, and logic patterns.',
                    'GLOBAL',
                    'MATH',
                    'ALL',
                    'ACTIVE',
                    15,
                    2,
                    750,
                    75,
                    'badge_olympiad_math_2026'
                );
            """.trimIndent())

            // Seed questions
            stmt.execute("""
                INSERT INTO tournament_questions (
                    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, points
                ) VALUES (
                    '$seedQuestion1Id',
                    '$seedTournamentId',
                    1,
                    'ما ناتج العملية: 147 + 258؟',
                    'What is 147 + 258?',
                    '["395", "405", "415", "407"]',
                    '["395", "405", "415", "407"]',
                    1,
                    20
                );
            """.trimIndent())

            stmt.execute("""
                INSERT INTO tournament_questions (
                    id, tournament_id, question_index, prompt_ar, prompt_en, options_ar, options_en, correct_option_index, points
                ) VALUES (
                    '$seedQuestion2Id',
                    '$seedTournamentId',
                    2,
                    'ما هو العدد التالي: 3، 6، 12، 24؟',
                    'What is next: 3, 6, 12, 24?',
                    '["36", "48", "30", "42"]',
                    '["36", "48", "30", "42"]',
                    1,
                    20
                );
            """.trimIndent())

            stmt.execute("""
                INSERT INTO tournament_stages (
                    id, tournament_id, stage_name, stage_index, start_time, end_time, passing_score, max_qualifiers, status
                ) VALUES (
                    '${UUID.randomUUID()}',
                    '$seedTournamentId',
                    'QUALIFIER',
                    1,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP,
                    40,
                    32,
                    'ACTIVE'
                );
            """.trimIndent())
        }
    }


    @AfterEach
    fun tearDown() {
        if (!connection.isClosed) {
            connection.close()
        }
    }

    private fun Application.testTournamentModule() {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                encodeDefaults = true
            })
        }
        install(Authentication) {
            provider("auth-jwt") {
                authenticate { context ->
                    context.call.request.headers["Test-Subject"]?.let { id ->
                        val jwt = com.auth0.jwt.JWT.create().withSubject(id)
                            .sign(com.auth0.jwt.algorithms.Algorithm.none())
                        context.principal(io.ktor.server.auth.jwt.JWTPrincipal(com.auth0.jwt.JWT.decode(jwt)))
                    }
                }
            }
        }

        routing {
            tournamentRoutes(
                tournamentRepository = repository,
                catalogOnly = false,
                authProvider = "auth-jwt",
                transactionRunner = { block -> block(connection) }
            )
        }
    }

    @Test
    fun testListTournaments() = testApplication {
        application { testTournamentModule() }

        val response = client.get("/api/v1/tournaments")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("global-math-olympiad-2026"))
    }

    @Test
    fun testGetTournamentDetails() = testApplication {
        application { testTournamentModule() }

        val response = client.get("/api/v1/tournaments/$seedTournamentId")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains(seedTournamentId))
        assertTrue(body.contains("GLOBAL"))
    }

    @Test
    fun testGetTournamentQuestionsHidesAnswers() = testApplication {
        application { testTournamentModule() }

        val response = client.get("/api/v1/tournaments/$seedTournamentId/questions")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("optionsAr"))
        // Strict anti-cheat: questions endpoint MUST NOT leak correct_option_index
        assertTrue(!body.contains("correct_option_index") && !body.contains("correctOptionIndex"))
    }

    @Test
    fun testRegisterAndSubmitTournament() = testApplication {
        val testUserId = UUID.randomUUID()
        application { testTournamentModule() }

        // 1. Register
        val regResponse = client.post("/api/v1/tournaments/$seedTournamentId/register") {
            header("Test-Subject", testUserId.toString())
        }
        assertEquals(HttpStatusCode.OK, regResponse.status)
        val regBody = regResponse.bodyAsText()
        assertTrue(regBody.contains("true"))

        // 2. Submit answers (Question 1 correct answer index 1, Question 2 correct answer index 1)
        val submitPayload = """
            {
                "answers": {
                    "$seedQuestion1Id": 1,
                    "$seedQuestion2Id": 1
                },
                "timeTakenSeconds": 180
            }
        """.trimIndent()

        val submitResponse = client.post("/api/v1/tournaments/$seedTournamentId/submit") {
            header("Test-Subject", testUserId.toString())
            contentType(ContentType.Application.Json)
            setBody(submitPayload)
        }
        assertEquals(HttpStatusCode.OK, submitResponse.status)
        val submitBody = submitResponse.bodyAsText()
        assertTrue(submitBody.contains("\"success\":true") || submitBody.contains("\"success\": true"))
        assertTrue(submitBody.contains("certificateId"))

        // 3. Prevent duplicate submission / anti-cheat replay
        val replayResponse = client.post("/api/v1/tournaments/$seedTournamentId/submit") {
            header("Test-Subject", testUserId.toString())
            contentType(ContentType.Application.Json)
            setBody(submitPayload)
        }
        assertEquals(HttpStatusCode.OK, replayResponse.status)
        val replayBody = replayResponse.bodyAsText()
        assertTrue(replayBody.contains("already submitted") || replayBody.contains("immutable"))

        // 4. Fetch Leaderboard
        val lbResponse = client.get("/api/v1/tournaments/$seedTournamentId/leaderboard") {
            header("Test-Subject", testUserId.toString())
        }
        assertEquals(HttpStatusCode.OK, lbResponse.status)
        val lbBody = lbResponse.bodyAsText()
        assertTrue(lbBody.contains("entries"))

        // 5. Fetch Certificate
        val certResponse = client.get("/api/v1/tournaments/$seedTournamentId/certificate") {
            header("Test-Subject", testUserId.toString())
        }
        assertEquals(HttpStatusCode.OK, certResponse.status)
        val certBody = certResponse.bodyAsText()
        assertTrue(certBody.contains("authenticityHash"))
        assertTrue(certBody.contains("certificateId"))
    }

    @Test
    fun testChildSafetyPseudonymMaskingOnLeaderboard() = testApplication {
        val childUserId = UUID.randomUUID()
        application { testTournamentModule() }

        // Enable child mode for this user in user_child_safety table
        connection.createStatement().use { stmt ->
            stmt.execute("INSERT INTO user_child_safety (user_id, is_child_mode, parent_consent_verified) VALUES ('$childUserId', true, true)")
            stmt.execute("INSERT INTO profiles (id, email, name) VALUES ('$childUserId', 'child@rtiqa.global', 'Private Child Name')")
        }

        // Register and submit
        client.post("/api/v1/tournaments/$seedTournamentId/register") {
            header("Test-Subject", childUserId.toString())
        }
        client.post("/api/v1/tournaments/$seedTournamentId/submit") {
            header("Test-Subject", childUserId.toString())
            contentType(ContentType.Application.Json)
            setBody("""{"answers": {"$seedQuestion1Id": 1}, "timeTakenSeconds": 120}""")
        }

        // Leaderboard check
        val lbResponse = client.get("/api/v1/tournaments/$seedTournamentId/leaderboard") {
            header("Test-Subject", childUserId.toString())
        }
        val lbBody = lbResponse.bodyAsText()
        // Must NOT leak "Private Child Name" or email
        assertTrue(!lbBody.contains("Private Child Name"))
        assertTrue(!lbBody.contains("child@rtiqa.global"))
        // Must contain child pseudonym
        assertTrue(lbBody.contains("البطل الصغير") || lbBody.contains("Young Scholar"))
    }

    @Test
    fun testInvalidTournamentIdReturnsBadRequest() = testApplication {
        application { testTournamentModule() }

        val response = client.get("/api/v1/tournaments/not-a-valid-uuid")
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testUnauthorizedRegisterWhenNoUser() = testApplication {
        application { testTournamentModule() }

        val response = client.post("/api/v1/tournaments/$seedTournamentId/register")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testTeamRegistrationFlow() = testApplication {
        val captainUserId = UUID.randomUUID()
        val member1 = UUID.randomUUID()
        val member2 = UUID.randomUUID()
        application { testTournamentModule() }

        val payload = """
            {
                "teamName": "صقور رتقاء",
                "memberUserIds": ["$member1", "$member2"]
            }
        """.trimIndent()

        val response = client.post("/api/v1/tournaments/$seedTournamentId/teams/register") {
            header("Test-Subject", captainUserId.toString())
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("صقور رتقاء"))
        assertTrue(body.contains("true"))
    }

    @Test
    fun testStagesInspection() = testApplication {
        application { testTournamentModule() }

        val response = client.get("/api/v1/tournaments/$seedTournamentId/stages")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("QUALIFIER"))
    }

    @Test
    fun testPublicCertificateVerification() = testApplication {
        val testUserId = UUID.randomUUID()
        application { testTournamentModule() }

        // Register and submit
        client.post("/api/v1/tournaments/$seedTournamentId/register") {
            header("Test-Subject", testUserId.toString())
        }
        val submitPayload = """
            {
                "answers": {
                    "$seedQuestion1Id": 1,
                    "$seedQuestion2Id": 1
                },
                "timeTakenSeconds": 150
            }
        """.trimIndent()
        client.post("/api/v1/tournaments/$seedTournamentId/submit") {
            header("Test-Subject", testUserId.toString())
            contentType(ContentType.Application.Json)
            setBody(submitPayload)
        }

        // Fetch certificate
        val certResponse = client.get("/api/v1/tournaments/$seedTournamentId/certificate") {
            header("Test-Subject", testUserId.toString())
        }
        assertEquals(HttpStatusCode.OK, certResponse.status)
        val certBody = certResponse.bodyAsText()
        val certIdRegex = """"certificateId":"([^"]+)"""".toRegex()
        val certId = checkNotNull(certIdRegex.find(certBody)?.groupValues?.get(1))

        // Public verification test
        val verifyResponse = client.get("/api/v1/tournaments/verify-cert/$certId")
        assertEquals(HttpStatusCode.OK, verifyResponse.status)
        val verifyBody = verifyResponse.bodyAsText()
        assertTrue(verifyBody.contains("\"isValid\":true") || verifyBody.contains("\"isValid\": true"))
        assertTrue(verifyBody.contains("OFFICIALLY_VERIFIED_AUTHENTIC"))
        assertTrue(verifyBody.contains("authenticityHash"))

        // Verification of nonexistent cert returns 404
        val nonExistentVerify = client.get("/api/v1/tournaments/verify-cert/RTIQA-FAKE-CERT-999")
        assertEquals(HttpStatusCode.NotFound, nonExistentVerify.status)
    }

    @Test
    fun testAppealsSubmission() = testApplication {
        val testUserId = UUID.randomUUID()
        application { testTournamentModule() }

        val appealPayload = """
            {
                "questionId": "$seedQuestion1Id",
                "reason": "There were two possible interpretations of the math phrasing."
            }
        """.trimIndent()

        val response = client.post("/api/v1/tournaments/$seedTournamentId/appeals") {
            header("Test-Subject", testUserId.toString())
            contentType(ContentType.Application.Json)
            setBody(appealPayload)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("PENDING"))
        assertTrue(body.contains("appealId"))
    }

    @Test
    fun testParticipantWithdrawal() = testApplication {
        val testUserId = UUID.randomUUID()
        application { testTournamentModule() }

        client.post("/api/v1/tournaments/$seedTournamentId/register") {
            header("Test-Subject", testUserId.toString())
        }

        val withdrawResponse = client.post("/api/v1/tournaments/$seedTournamentId/withdraw") {
            header("Test-Subject", testUserId.toString())
        }
        assertEquals(HttpStatusCode.OK, withdrawResponse.status)
        val body = withdrawResponse.bodyAsText()
        assertTrue(body.contains("true"))
    }

    @Test
    fun testStageAdvancementAndDisqualification() = testApplication {
        val testUserId = UUID.randomUUID()
        application { testTournamentModule() }

        // Stage advance
        val advanceResponse = client.post("/api/v1/tournaments/$seedTournamentId/advance-stage?stageIndex=1")
        assertEquals(HttpStatusCode.OK, advanceResponse.status)
        val advanceBody = advanceResponse.bodyAsText()
        assertTrue(advanceBody.contains("nextStageIndex"))

        // Disqualify
        val dqResponse = client.post("/api/v1/tournaments/$seedTournamentId/disqualify?targetUserId=$testUserId&reason=Tampering")
        assertEquals(HttpStatusCode.OK, dqResponse.status)
        val dqBody = dqResponse.bodyAsText()
        assertTrue(dqBody.contains("disqualified"))
    }
}

