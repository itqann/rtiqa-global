package com.rtiqa.backend.games

import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

class GameSyncRepository {

    fun syncRounds(
        conn: Connection,
        userId: UUID,
        rounds: List<GameSessionSyncItemDto>
    ): GameSyncBatchResponseDto {
        val sql = """
            SELECT session_id, newly_recorded, score, max_score, accuracy_percent,
                   xp_earned, coins_earned, cap_reached_today, diminished_reward_applied,
                   day_key_utc, played_at_ms, total_xp, total_coins, today_game_xp,
                   is_verified, record_type
            FROM mobile.record_verified_game_session(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        val results = mutableListOf<GameSyncedSessionResultDto>()
        var latestTotalXp = 0
        var latestTotalCoins = 0
        var latestTodayXp = 0

        conn.prepareStatement(sql).use { stmt ->
            for (round in rounds) {
                val evaluated = GameScoringPolicy.evaluate(round, latestTodayXp, 0)
                val playedAtInstant = round.playedAt?.takeIf { it > 0L }?.let { Instant.ofEpochMilli(it) }
                    ?: Instant.now()
                stmt.setString(1, round.sessionId)
                stmt.setString(2, round.gameType)
                stmt.setString(3, round.difficulty)
                stmt.setString(4, round.ageGroup)
                stmt.setInt(5, round.correctCount)
                stmt.setInt(6, round.totalCount)
                stmt.setInt(7, round.mistakesCount)
                stmt.setInt(8, round.durationSeconds)
                stmt.setInt(9, round.comboPeak)
                stmt.setTimestamp(10, Timestamp.from(playedAtInstant))
                stmt.setBoolean(11, evaluated.isVerified)
                stmt.setString(12, evaluated.recordType)

                stmt.executeQuery().use { rs ->
                    check(rs.next()) { "Missing result row from record_verified_game_session" }
                    latestTotalXp = rs.getInt("total_xp")
                    latestTotalCoins = rs.getInt("total_coins")
                    latestTodayXp = rs.getInt("today_game_xp")
                    results.add(
                        GameSyncedSessionResultDto(
                            sessionId = rs.getString("session_id"),
                            gameType = round.gameType,
                            difficulty = round.difficulty,
                            ageGroup = round.ageGroup,
                            newlyRecorded = rs.getBoolean("newly_recorded"),
                            score = rs.getInt("score"),
                            maxScore = rs.getInt("max_score"),
                            correctCount = round.correctCount,
                            totalCount = round.totalCount,
                            mistakesCount = round.mistakesCount,
                            durationSeconds = round.durationSeconds,
                            comboPeak = round.comboPeak,
                            accuracyPercent = rs.getInt("accuracy_percent"),
                            xpEarned = rs.getInt("xp_earned"),
                            coinsEarned = rs.getInt("coins_earned"),
                            capReachedToday = rs.getBoolean("cap_reached_today"),
                            diminishedRewardApplied = rs.getBoolean("diminished_reward_applied"),
                            dayKeyUtc = rs.getString("day_key_utc"),
                            playedAt = rs.getLong("played_at_ms"),
                            isVerified = rs.getBoolean("is_verified"),
                            recordType = rs.getString("record_type")
                        )
                    )
                }
            }
        }

        return GameSyncBatchResponseDto(
            success = true,
            results = results,
            totalXp = latestTotalXp,
            totalCoins = latestTotalCoins,
            todayGameXp = latestTodayXp,
            dailyXpCap = GameScoringPolicy.DAILY_GAME_XP_CAP,
            syncedAt = System.currentTimeMillis()
        )
    }

    fun getGameHistory(
        conn: Connection,
        userId: UUID,
        limit: Int = 50
    ): GameHistoryResponseDto? {
        val boundedLimit = limit.coerceIn(1, 100)

        var totalXp = 0
        var totalCoins = 0
        val profileSql = "SELECT level_xp, coins FROM mobile.profiles WHERE id = ?"
        conn.prepareStatement(profileSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return null
                totalXp = rs.getInt("level_xp")
                totalCoins = rs.getInt("coins")
            }
        }

        var todayGameXp = 0
        val todayXpSql = """
            SELECT COALESCE(SUM(xp_earned), 0) AS today_xp
            FROM mobile.user_game_records
            WHERE user_id = ? AND day_key_utc = (NOW() AT TIME ZONE 'UTC')::date
        """.trimIndent()
        conn.prepareStatement(todayXpSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) todayGameXp = rs.getInt("today_xp")
            }
        }

        val statsList = mutableListOf<GameBestScoreSummaryDto>()
        var totalRounds = 0
        val statsSql = """
            SELECT game_type, COALESCE(MAX(score), 0) AS best_score, COUNT(*) AS games_played
            FROM mobile.user_game_records
            WHERE user_id = ?
            GROUP BY game_type
        """.trimIndent()
        conn.prepareStatement(statsSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val count = rs.getInt("games_played")
                    totalRounds += count
                    statsList.add(
                        GameBestScoreSummaryDto(
                            gameType = rs.getString("game_type"),
                            bestScore = rs.getInt("best_score"),
                            gamesPlayed = count
                        )
                    )
                }
            }
        }

        val activeDays = mutableListOf<String>()
        val daysSql = """
            SELECT DISTINCT to_char(day_key_utc, 'YYYY-MM-DD') AS day_key
            FROM mobile.user_game_records
            WHERE user_id = ?
            ORDER BY day_key DESC
            LIMIT 30
        """.trimIndent()
        conn.prepareStatement(daysSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    activeDays.add(rs.getString("day_key"))
                }
            }
        }

        val records = mutableListOf<GameHistoryRecordDto>()
        val historySql = """
            SELECT session_id, game_type, difficulty, age_group, score, max_score,
                   correct_count, total_count, mistakes_count, accuracy_percent,
                   xp_earned, coins_earned, duration_seconds, combo_peak,
                   (EXTRACT(EPOCH FROM played_at) * 1000)::bigint AS played_at_ms,
                   to_char(day_key_utc, 'YYYY-MM-DD') AS day_key_utc,
                   is_verified, record_type
            FROM mobile.user_game_records
            WHERE user_id = ?
            ORDER BY played_at DESC, created_at DESC
            LIMIT ?
        """.trimIndent()
        conn.prepareStatement(historySql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setInt(2, boundedLimit)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    records.add(
                        GameHistoryRecordDto(
                            sessionId = rs.getString("session_id"),
                            gameType = rs.getString("game_type"),
                            difficulty = rs.getString("difficulty"),
                            ageGroup = rs.getString("age_group"),
                            score = rs.getInt("score"),
                            maxScore = rs.getInt("max_score"),
                            correctCount = rs.getInt("correct_count"),
                            totalCount = rs.getInt("total_count"),
                            mistakesCount = rs.getInt("mistakes_count"),
                            accuracyPercent = rs.getInt("accuracy_percent"),
                            xpEarned = rs.getInt("xp_earned"),
                            coinsEarned = rs.getInt("coins_earned"),
                            durationSeconds = rs.getInt("duration_seconds"),
                            comboPeak = rs.getInt("combo_peak"),
                            playedAt = rs.getLong("played_at_ms"),
                            dayKeyUtc = rs.getString("day_key_utc"),
                            isVerified = rs.getBoolean("is_verified"),
                            recordType = rs.getString("record_type")
                        )
                    )
                }
            }
        }

        return GameHistoryResponseDto(
            totalXp = totalXp,
            totalCoins = totalCoins,
            todayGameXp = todayGameXp,
            dailyXpCap = GameScoringPolicy.DAILY_GAME_XP_CAP,
            totalRounds = totalRounds,
            streakDays = GameScoringPolicy.computeConsecutiveDays(activeDays),
            statsByGame = statsList,
            records = records
        )
    }
}
