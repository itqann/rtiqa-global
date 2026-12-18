package com.rtiqa.backend.games

import com.rtiqa.backend.auth.configureSecurity
import com.rtiqa.backend.config.SupabaseConfig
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
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class GameSyncRoutesTest {

    private class InMemoryGameSyncHandler : GameSyncHandler {
        private val userTotals = mutableMapOf<UUID, Pair<Int, Int>>() // xp, coins
        private val records = mutableMapOf<UUID, MutableList<GameHistoryRecordDto>>()

        fun seedUser(userId: UUID, xp: Int = 0, coins: Int = 0) {
            userTotals[userId] = xp to coins
            records.putIfAbsent(userId, mutableListOf())
        }

        override suspend fun syncRounds(
            userId: UUID,
            rounds: List<GameSessionSyncItemDto>
        ): GameSyncBatchResponseDto? {
            val current = userTotals[userId] ?: return null
            var totalXp = current.first
            var totalCoins = current.second
            val userRecords = records.getOrPut(userId) { mutableListOf() }
            val dayKey = "2026-12-17"

            val syncedResults = rounds.map { round ->
                val existing = userRecords.firstOrNull { it.sessionId == round.sessionId }
                if (existing != null) {
                    val todayXp = userRecords.filter { it.dayKeyUtc == dayKey }.sumOf { it.xpEarned }
                    GameSyncedSessionResultDto(
                        sessionId = existing.sessionId,
                        gameType = existing.gameType,
                        difficulty = existing.difficulty,
                        ageGroup = existing.ageGroup,
                        newlyRecorded = false,
                        score = existing.score,
                        maxScore = existing.maxScore,
                        correctCount = existing.correctCount,
                        totalCount = existing.totalCount,
                        mistakesCount = existing.mistakesCount,
                        durationSeconds = existing.durationSeconds,
                        comboPeak = existing.comboPeak,
                        accuracyPercent = existing.accuracyPercent,
                        xpEarned = existing.xpEarned,
                        coinsEarned = existing.coinsEarned,
                        capReachedToday = todayXp >= GameScoringPolicy.DAILY_GAME_XP_CAP,
                        diminishedRewardApplied = false,
                        dayKeyUtc = existing.dayKeyUtc,
                        playedAt = existing.playedAt,
                        isVerified = existing.isVerified,
                        recordType = existing.recordType
                    )
                } else {
                    val todayXp = userRecords.filter { it.dayKeyUtc == dayKey }.sumOf { it.xpEarned }
                    val sameGameToday = userRecords.count { it.dayKeyUtc == dayKey && it.gameType == round.gameType && it.isVerified }
                    val evaluated = GameScoringPolicy.evaluate(round, todayXp, sameGameToday)
                    val playedAt = round.playedAt ?: 1_766_000_000_000L
                    val record = GameHistoryRecordDto(
                        sessionId = round.sessionId,
                        gameType = round.gameType,
                        difficulty = round.difficulty,
                        ageGroup = round.ageGroup,
                        score = evaluated.score,
                        maxScore = evaluated.maxScore,
                        correctCount = round.correctCount,
                        totalCount = round.totalCount,
                        mistakesCount = round.mistakesCount,
                        accuracyPercent = evaluated.accuracyPercent,
                        xpEarned = evaluated.xpEarned,
                        coinsEarned = evaluated.coinsEarned,
                        durationSeconds = round.durationSeconds,
                        comboPeak = round.comboPeak,
                        playedAt = playedAt,
                        dayKeyUtc = dayKey,
                        isVerified = evaluated.isVerified,
                        recordType = evaluated.recordType
                    )
                    userRecords.add(record)
                    totalXp += evaluated.xpEarned
                    totalCoins += evaluated.coinsEarned
                    userTotals[userId] = totalXp to totalCoins

                    GameSyncedSessionResultDto(
                        sessionId = record.sessionId,
                        gameType = record.gameType,
                        difficulty = record.difficulty,
                        ageGroup = record.ageGroup,
                        newlyRecorded = true,
                        score = record.score,
                        maxScore = record.maxScore,
                        correctCount = record.correctCount,
                        totalCount = record.totalCount,
                        mistakesCount = record.mistakesCount,
                        durationSeconds = record.durationSeconds,
                        comboPeak = record.comboPeak,
                        accuracyPercent = record.accuracyPercent,
                        xpEarned = record.xpEarned,
                        coinsEarned = record.coinsEarned,
                        capReachedToday = evaluated.capReachedToday,
                        diminishedRewardApplied = evaluated.diminishedRewardApplied,
                        dayKeyUtc = record.dayKeyUtc,
                        playedAt = record.playedAt,
                        isVerified = evaluated.isVerified,
                        recordType = evaluated.recordType
                    )
                }
            }

            val updatedTodayXp = userRecords.filter { it.dayKeyUtc == dayKey }.sumOf { it.xpEarned }
            return GameSyncBatchResponseDto(
                success = true,
                results = syncedResults,
                totalXp = totalXp,
                totalCoins = totalCoins,
                todayGameXp = updatedTodayXp,
                syncedAt = 1_766_000_000_000L
            )
        }

        override suspend fun getHistory(userId: UUID, limit: Int): GameHistoryResponseDto? {
            val totals = userTotals[userId] ?: return null
            val list = records[userId].orEmpty().sortedByDescending { it.playedAt }.take(limit)
            val stats = list.groupBy { it.gameType }.map { (type, items) ->
                GameBestScoreSummaryDto(
                    gameType = type,
                    bestScore = items.maxOf { it.score },
                    gamesPlayed = items.size
                )
            }
            return GameHistoryResponseDto(
                totalXp = totals.first,
                totalCoins = totals.second,
                todayGameXp = list.filter { it.dayKeyUtc == "2026-12-17" }.sumOf { it.xpEarned },
                totalRounds = list.size,
                streakDays = if (list.isEmpty()) 0 else 1,
                statsByGame = stats,
                records = list
            )
        }
    }

    private fun Application.installTestEnv(
        activeUserId: UUID?, handler: GameSyncHandler, available: Boolean = true,
        supportedGameTypes: Set<String> = GameScoringPolicy.VALID_GAME_TYPES
    ) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
        }
        install(Authentication) {
            provider("auth-jwt") {
                authenticate { ctx ->
                    if (activeUserId != null) {
                        val jwt = com.auth0.jwt.JWT.create().withSubject(activeUserId.toString()).sign(
                            com.auth0.jwt.algorithms.Algorithm.HMAC256("test-only-unused")
                        )
                        ctx.principal(JWTPrincipal(com.auth0.jwt.JWT.decode(jwt)))
                    }
                }
            }
        }
        routing { gameSyncRoutes(handler, available = available, supportedGameTypes = supportedGameTypes) }
    }

    @Test
    fun `identity release refuses authenticated game requests without calling storage`() = testApplication {
        val blocked = object : GameSyncHandler {
            override suspend fun syncRounds(userId: UUID, rounds: List<GameSessionSyncItemDto>) =
                error("Unexpected write")
            override suspend fun getHistory(userId: UUID, limit: Int) = error("Unexpected read")
        }
        application { installTestEnv(UUID.randomUUID(), blocked, available = false) }
        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/api/v1/games/records").status)
        assertEquals(HttpStatusCode.ServiceUnavailable, client.post("/api/v1/games/records/sync").status)
    }

    @Test
    fun `unauthenticated requests to game sync and history return 401 even with spoofed headers`() = testApplication {
        val handler = InMemoryGameSyncHandler()
        application {
            install(ContentNegotiation) { json() }
            configureSecurity(SupabaseConfig("https://example.invalid", "local"))
            routing { gameSyncRoutes(handler) }
        }
        val fakeUserId = UUID.randomUUID()

        val syncResponse = client.post("/api/v1/games/records/sync") {
            header("X-User-Id", fakeUserId.toString())
            contentType(ContentType.Application.Json)
            setBody("""{"rounds":[]}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, syncResponse.status)

        val historyResponse = client.get("/api/v1/games/records") {
            header("X-User-Id", fakeUserId.toString())
        }
        assertEquals(HttpStatusCode.Unauthorized, historyResponse.status)
    }

    @Test
    fun `server ignores tampered client xp score coins and prevents duplicate session rewards`() = testApplication {
        val userA = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply { seedUser(userA, xp = 100, coins = 10) }
        application { installTestEnv(userA, handler) }

        val tamperedPayload = """
            {
              "rounds": [
                {
                  "sessionId": "session_tamper_001",
                  "gameType": "MATH_SPEED",
                  "difficulty": "MEDIUM",
                  "ageGroup": "JUNIORS",
                  "correctCount": 6,
                  "totalCount": 8,
                  "mistakesCount": 2,
                  "durationSeconds": 40,
                  "comboPeak": 4,
                  "score": 999999,
                  "xpEarned": 888888,
                  "coinsEarned": 777777
                }
              ]
            }
        """.trimIndent()

        val firstRes = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody(tamperedPayload)
        }
        assertEquals(HttpStatusCode.OK, firstRes.status)
        val firstBody = Json.decodeFromString<GameSyncBatchResponseDto>(firstRes.bodyAsText())
        assertTrue(firstBody.success)
        assertEquals(1, firstBody.results.size)
        val firstRound = firstBody.results.single()
        assertTrue(firstRound.newlyRecorded)
        assertTrue(firstRound.xpEarned in 1..180)
        assertNotEquals(888888, firstRound.xpEarned)
        assertNotEquals(999999, firstRound.score)
        assertNotEquals(777777, firstRound.coinsEarned)
        assertEquals(100 + firstRound.xpEarned, firstBody.totalXp)
        assertEquals(10 + firstRound.coinsEarned, firstBody.totalCoins)

        // Duplicate replay must not credit XP or coins a second time
        val replayRes = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody(tamperedPayload)
        }
        assertEquals(HttpStatusCode.OK, replayRes.status)
        val replayBody = Json.decodeFromString<GameSyncBatchResponseDto>(replayRes.bodyAsText())
        assertFalse(replayBody.results.single().newlyRecorded)
        assertEquals(firstBody.totalXp, replayBody.totalXp)
        assertEquals(firstBody.totalCoins, replayBody.totalCoins)
    }

    @Test
    fun `invalid game metrics and oversized or duplicate batch items are rejected with 400`() = testApplication {
        val userA = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply { seedUser(userA) }
        application { installTestEnv(userA, handler) }

        val invalidPayloads = listOf(
            """{"rounds":[{"sessionId":"private_round","gameType":"PRIVATE_INPUT"}""",
            """{"rounds":[]}""",
            """{"rounds":[{"sessionId":"bad","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":1,"totalCount":5,"durationSeconds":20}]}""",
            """{"rounds":[{"sessionId":"valid_session_1","gameType":"UNKNOWN","difficulty":"EASY","correctCount":1,"totalCount":5,"durationSeconds":20}]}""",
            """{"rounds":[{"sessionId":"valid_session_2","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":10,"totalCount":5,"durationSeconds":20}]}""",
            """{"rounds":[{"sessionId":"valid_session_3","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":2,"totalCount":5,"durationSeconds":-5}]}""",
            """{"rounds":[{"sessionId":"valid_session_4","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":2,"totalCount":5,"durationSeconds":20,"comboPeak":5}]}""",
            """{"rounds":[{"sessionId":"dup_session_123","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":2,"totalCount":5,"durationSeconds":20},{"sessionId":"dup_session_123","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":2,"totalCount":5,"durationSeconds":20}]}"""
        )

        for (payload in invalidPayloads) {
            val res = client.post("/api/v1/games/records/sync") {
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            assertEquals(HttpStatusCode.BadRequest, res.status, "Expected 400 for payload: $payload")
            assertFalse(res.bodyAsText().contains("PRIVATE_INPUT"))
        }
    }

    @Test
    fun `implausible speed and zero correct yield zero xp and accounts stay isolated`() = testApplication {
        val userA = UUID.randomUUID()
        val userB = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply {
            seedUser(userA, xp = 50, coins = 5)
            seedUser(userB, xp = 0, coins = 0)
        }
        application { installTestEnv(userA, handler) }

        val res = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody(
                """
                {
                  "rounds": [
                    {"sessionId":"fast_hack_001","gameType":"LOGIC_PUZZLE","difficulty":"EXPERT","ageGroup":"TEENS_ADULTS","correctCount":5,"totalCount":5,"mistakesCount":0,"durationSeconds":1,"comboPeak":5},
                    {"sessionId":"zero_score_001","gameType":"WORD_VOCAB","difficulty":"MEDIUM","ageGroup":"JUNIORS","correctCount":0,"totalCount":5,"mistakesCount":5,"durationSeconds":25,"comboPeak":0},
                    {"sessionId":"legit_round_01","gameType":"SCIENCE_TRIVIA","difficulty":"HARD","ageGroup":"TEENS_ADULTS","correctCount":5,"totalCount":5,"mistakesCount":0,"durationSeconds":35,"comboPeak":5}
                  ]
                }
                """.trimIndent()
            )
        }
        assertEquals(HttpStatusCode.OK, res.status)
        val body = Json.decodeFromString<GameSyncBatchResponseDto>(res.bodyAsText())
        assertEquals(0, body.results[0].xpEarned)
        assertEquals(0, body.results[0].coinsEarned)
        assertEquals(0, body.results[1].xpEarned)
        assertEquals(0, body.results[1].score)
        assertTrue(body.results[2].xpEarned > 0)

        val historyA = Json.decodeFromString<GameHistoryResponseDto>(
            client.get("/api/v1/games/records").bodyAsText()
        )
        assertEquals(3, historyA.totalRounds)
        assertEquals(50 + body.results[2].xpEarned, historyA.totalXp)
        assertNull(handler.getHistory(userB, 50)?.records?.firstOrNull())
    }

    @Test
    fun `server independently verifies answers and differentiates training mode from verified achievements`() = testApplication {
        val userA = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply { seedUser(userA, xp = 0, coins = 0) }
        application { installTestEnv(userA, handler) }

        val payload = """
            {
              "rounds": [
                {
                  "sessionId": "verified_math_001",
                  "gameType": "MATH_SPEED",
                  "difficulty": "MEDIUM",
                  "ageGroup": "JUNIORS",
                  "recordType": "VERIFIED_ACHIEVEMENT",
                  "correctCount": 3,
                  "totalCount": 3,
                  "mistakesCount": 0,
                  "durationSeconds": 15,
                  "comboPeak": 3,
                  "items": [
                    {"itemId": "12 + 8 = ?", "selectedAnswer": "20", "isCorrect": true, "responseTimeMs": 4000},
                    {"itemId": "30 - 7 = ?", "selectedAnswer": "23", "isCorrect": true, "responseTimeMs": 4500},
                    {"itemId": "6 * 5 = ?", "selectedAnswer": "30", "isCorrect": true, "responseTimeMs": 5000}
                  ]
                },
                {
                  "sessionId": "training_round_001",
                  "gameType": "WORD_VOCAB",
                  "difficulty": "EASY",
                  "ageGroup": "JUNIORS",
                  "recordType": "TRAINING",
                  "correctCount": 4,
                  "totalCount": 4,
                  "mistakesCount": 0,
                  "durationSeconds": 20,
                  "comboPeak": 4
                }
              ]
            }
        """.trimIndent()

        val res = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.OK, res.status)
        val body = Json.decodeFromString<GameSyncBatchResponseDto>(res.bodyAsText())
        val mathRes = body.results[0]
        val trainingRes = body.results[1]

        assertTrue(mathRes.isVerified)
        assertEquals("VERIFIED_ACHIEVEMENT", mathRes.recordType)
        assertTrue(mathRes.xpEarned > 10)
        assertTrue(mathRes.coinsEarned > 0)

        assertFalse(trainingRes.isVerified)
        assertEquals("TRAINING", trainingRes.recordType)
        assertTrue(trainingRes.xpEarned in 1..5)
        assertEquals(0, trainingRes.coinsEarned)
    }
    @Test
    fun `official math release rejects other game uploads without writing any round`() = testApplication {
        val user = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply { seedUser(user) }
        application { installTestEnv(user, handler, supportedGameTypes = setOf("MATH_SPEED")) }
        val mixed = """{"rounds":[
            {"sessionId":"math_scope_001","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":1,"totalCount":1,"durationSeconds":5},
            {"sessionId":"other_scope_001","gameType":"MEMORY_MATRIX","difficulty":"EASY","correctCount":1,"totalCount":1,"durationSeconds":5}
        ]}"""
        val response = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json); setBody(mixed)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals(0, handler.getHistory(user, 50)?.totalRounds)
        val math = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody("""{"rounds":[{"sessionId":"math_scope_001","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":1,"totalCount":1,"durationSeconds":5}]}""")
        }
        assertEquals(HttpStatusCode.OK, math.status)
        assertEquals(1, handler.getHistory(user, 50)?.totalRounds)
    }

    @Test
    fun `V17 accepts a mixed batch once and rejects unreleased games atomically`() = testApplication {
        val user = UUID.randomUUID()
        val handler = InMemoryGameSyncHandler().apply { seedUser(user) }
        val games = com.rtiqa.backend.database.ReleaseSchema.supportedGames
        assertEquals(setOf("MATH_SPEED", "MEMORY_MATRIX"), games)
        application { installTestEnv(user, handler, supportedGameTypes = games) }
        val mixed = """{"rounds":[
            {"sessionId":"unified_math","gameType":"MATH_SPEED","difficulty":"EASY","correctCount":1,"totalCount":1,"durationSeconds":5},
            {"sessionId":"unified_memory","gameType":"MEMORY_MATRIX","difficulty":"EASY","correctCount":4,"totalCount":4,"durationSeconds":10}
        ]}"""
        val blocked = client.post("/api/v1/games/records/sync") {
            contentType(ContentType.Application.Json)
            setBody(mixed.replace("MEMORY_MATRIX", "LOGIC_PUZZLE"))
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, blocked.status)
        assertEquals(0, handler.getHistory(user, 50)?.totalRounds)
        repeat(2) {
            val accepted = client.post("/api/v1/games/records/sync") {
                contentType(ContentType.Application.Json)
                setBody(mixed)
            }
            assertEquals(HttpStatusCode.OK, accepted.status)
            assertEquals(2, handler.getHistory(user, 50)?.totalRounds)
        }
    }
}
