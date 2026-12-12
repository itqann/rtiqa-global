package com.rtiqa.backend.sync

import org.slf4j.LoggerFactory
import java.sql.Connection
import java.util.UUID

class UserSyncRepository {
    private val logger = LoggerFactory.getLogger(UserSyncRepository::class.java)

    fun getUserProfile(conn: Connection, userId: UUID): UserProfileResponseDto? {
        val profileSql = """
            SELECT id, email, name, avatar_url, level_xp, streak_days 
            FROM profiles 
            WHERE id = ?
        """.trimIndent()

        var profile: UserProfileResponseDto? = null
        conn.prepareStatement(profileSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    profile = UserProfileResponseDto(
                        userId = rs.getString("id"),
                        email = rs.getString("email"),
                        name = rs.getString("name"),
                        avatarUrl = rs.getString("avatar_url"),
                        totalXp = rs.getInt("level_xp"),
                        streakDays = rs.getInt("streak_days"),
                        childSafety = null
                    )
                }
            }
        }

        if (profile == null) {
            return null
        }

        val childSafetySql = """
            SELECT is_child_mode, parent_consent_verified, max_daily_minutes, content_filter_level 
            FROM user_child_safety 
            WHERE user_id = ?
        """.trimIndent()

        var safety: ChildSafetyDto? = null
        conn.prepareStatement(childSafetySql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    safety = ChildSafetyDto(
                        isChildMode = rs.getBoolean("is_child_mode"),
                        parentConsentVerified = rs.getBoolean("parent_consent_verified"),
                        maxDailyMinutes = rs.getInt("max_daily_minutes"),
                        contentFilterLevel = rs.getString("content_filter_level") ?: "STRICT"
                    )
                }
            }
        }

        return profile?.copy(childSafety = safety)
    }

    fun updateChildSafety(conn: Connection, userId: UUID, dto: ChildSafetyDto): ChildSafetyDto {
        require(dto.isChildMode && !dto.parentConsentVerified && dto.contentFilterLevel == "STRICT" && dto.maxDailyMinutes in 5..60)
        val checkSql = "SELECT 1 FROM user_child_safety WHERE user_id = ?"
        val exists = conn.prepareStatement(checkSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { it.next() }
        }

        if (exists) {
            val updateSql = """
                UPDATE user_child_safety 
                SET is_child_mode = ?, parent_consent_verified = ?, max_daily_minutes = LEAST(max_daily_minutes, ?), content_filter_level = ?, updated_at = CURRENT_TIMESTAMP 
                WHERE user_id = ?
            """.trimIndent()
            conn.prepareStatement(updateSql).use { stmt ->
                stmt.setBoolean(1, dto.isChildMode)
                stmt.setBoolean(2, dto.parentConsentVerified)
                stmt.setInt(3, dto.maxDailyMinutes)
                stmt.setString(4, dto.contentFilterLevel)
                stmt.setObject(5, userId)
                stmt.executeUpdate()
            }
        } else {
            val insertSql = """
                INSERT INTO user_child_safety (user_id, is_child_mode, parent_consent_verified, max_daily_minutes, content_filter_level, updated_at) 
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
            """.trimIndent()
            conn.prepareStatement(insertSql).use { stmt ->
                stmt.setObject(1, userId)
                stmt.setBoolean(2, dto.isChildMode)
                stmt.setBoolean(3, dto.parentConsentVerified)
                stmt.setInt(4, dto.maxDailyMinutes)
                stmt.setString(5, dto.contentFilterLevel)
                stmt.executeUpdate()
            }
        }

        conn.prepareStatement("SELECT max_daily_minutes FROM user_child_safety WHERE user_id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                check(rs.next()) { "Child safety record not persisted" }
                return dto.copy(maxDailyMinutes = rs.getInt("max_daily_minutes"), parentConsentVerified = false)
            }
        }
    }

    fun getUserDataExport(conn: Connection, userId: UUID): UserDataExportDto {
        val userProfile = getUserProfile(conn, userId)
        val email = userProfile?.email ?: "user-$userId@rtiqa.global"
        val name = userProfile?.name ?: "Rtiqa Learner"
        val xp = userProfile?.totalXp ?: 0
        val streak = userProfile?.streakDays ?: 0
        val safety = userProfile?.childSafety

        var gamesCount = 0
        conn.prepareStatement("SELECT COUNT(*) AS cnt FROM user_game_records WHERE user_id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { if (it.next()) gamesCount = it.getInt("cnt") }
        }

        var challengesCount = 0
        conn.prepareStatement("SELECT COUNT(*) AS cnt FROM user_challenge_records WHERE user_id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { if (it.next()) challengesCount = it.getInt("cnt") }
        }

        var skillsCount = 0
        conn.prepareStatement("SELECT COUNT(*) AS cnt FROM user_skills WHERE user_id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { if (it.next()) skillsCount = it.getInt("cnt") }
        }

        val exportDto = UserDataExportDto(
            userId = userId.toString(),
            exportedAt = System.currentTimeMillis(),
            email = email,
            name = name,
            childSafety = safety,
            totalXp = xp,
            streakDays = streak,
            gameRecordsCount = gamesCount,
            challengeRecordsCount = challengesCount,
            skillsCount = skillsCount
        )

        try {
            // Save audit export record
            val payloadJson = """{"userId":"$userId","exportedAt":${exportDto.exportedAt},"totalXp":$xp,"gamesCount":$gamesCount,"challengesCount":$challengesCount,"skillsCount":$skillsCount}"""
            val auditSql = "INSERT INTO user_data_exports (user_id, status, export_payload, created_at) VALUES (?, 'COMPLETED', ?, CURRENT_TIMESTAMP)"
            conn.prepareStatement(auditSql).use { stmt ->
                stmt.setObject(1, userId)
                stmt.setString(2, payloadJson)
                stmt.executeUpdate()
            }
        } catch (e: Exception) {
            logger.warn("Could not record export audit log: ${e.message}")
        }

        return exportDto
    }

    fun deleteUserAccount(conn: Connection, userId: UUID): Boolean {
        // Right to be Forgotten (GDPR Art. 17 / COPPA)
        // Order of deletion prevents foreign key constraints violations
        val tables = listOf(
            "user_data_exports",
            "user_skills",
            "user_challenge_records",
            "user_game_records",
            "user_child_safety",
            "progress_records",
            "enrollments",
            "organization_members",
            "profiles"
        )

        for (table in tables) {
            try {
                val col = if (table == "profiles") "id" else "user_id"
                val deleteSql = "DELETE FROM $table WHERE $col = ?"
                conn.prepareStatement(deleteSql).use { stmt ->
                    stmt.setObject(1, userId)
                    stmt.executeUpdate()
                }
            } catch (e: Exception) {
                logger.warn("Failed deletion on table $table: ${e.message}")
            }
        }

        return true
    }

    fun processSyncPayload(conn: Connection, payload: SyncPayloadDto): SyncResponseDto {
        val userUuid = try {
            UUID.fromString(payload.userId)
        } catch (e: Exception) {
            return SyncResponseDto(
                success = false,
                syncedAt = System.currentTimeMillis(),
                serverMessage = "Invalid UUID format for userId: ${payload.userId}"
            )
        }

        var insertedCount = 0
        for (rawItem in payload.progressUpdates) {
            val payloadStr = rawItem["payload"]
            val item = if (!payloadStr.isNullOrBlank()) {
                val parsed = mutableMapOf<String, String>()
                try {
                    val regex = """"(\w+)"\s*:\s*([^,}]+)""".toRegex()
                    regex.findAll(payloadStr).forEach { m ->
                        val k = m.groupValues[1]
                        val v = m.groupValues[2].trim().trim('"')
                        parsed[k] = v
                    }
                } catch (e: Exception) {
                    logger.warn("Could not regex parse payload string: ${e.message}")
                }
                rawItem + parsed
            } else {
                rawItem
            }

            val type = item["type"] ?: continue
            when (type) {
                "game_record" -> {
                    val gameType = item["game_type"] ?: "MATH_SPEED"
                    val difficulty = item["difficulty"] ?: "EASY"
                    val score = item["score"]?.toIntOrNull() ?: 0
                    // Offline game claims are unverified personal practice, not official XP.
                    val xpEarned = 0

                    val insertGameSql = """
                        INSERT INTO user_game_records (user_id, game_type, difficulty, score, xp_earned, created_at) 
                        VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                    """.trimIndent()
                    conn.prepareStatement(insertGameSql).use { stmt ->
                        stmt.setObject(1, userUuid)
                        stmt.setString(2, gameType)
                        stmt.setString(3, difficulty)
                        stmt.setInt(4, score)
                        stmt.setInt(5, xpEarned)
                        stmt.executeUpdate()
                    }

                    insertedCount++
                }

                "challenge_record" -> {
                    val challengeId = item["challenge_id"] ?: continue
                    val progress = item["current_progress"]?.toIntOrNull() ?: 0
                    val target = item["target_count"]?.toIntOrNull() ?: 1
                    val isCompleted = item["is_completed"]?.toBooleanStrictOrNull() ?: false
                    val isRewardClaimed = item["is_reward_claimed"]?.toBooleanStrictOrNull() ?: false
                    val resetTimestamp = item["reset_timestamp"]?.toLongOrNull() ?: 0L

                    // Check existence for idempotent reward claim de-duplication
                    val checkChallengeSql = """
                        SELECT id, is_reward_claimed 
                        FROM user_challenge_records 
                        WHERE user_id = ? AND challenge_id = ? AND reset_timestamp = ?
                    """.trimIndent()

                    var exists = false
                    var existingClaimed = false
                    conn.prepareStatement(checkChallengeSql).use { stmt ->
                        stmt.setObject(1, userUuid)
                        stmt.setString(2, challengeId)
                        stmt.setLong(3, resetTimestamp)
                        stmt.executeQuery().use { rs ->
                            if (rs.next()) {
                                exists = true
                                existingClaimed = rs.getBoolean("is_reward_claimed")
                            }
                        }
                    }

                    if (exists) {
                        val updateSql = """
                            UPDATE user_challenge_records 
                            SET current_progress = ?, target_count = ?, is_completed = ?, is_reward_claimed = ?, updated_at = CURRENT_TIMESTAMP 
                            WHERE user_id = ? AND challenge_id = ? AND reset_timestamp = ?
                        """.trimIndent()
                        conn.prepareStatement(updateSql).use { stmt ->
                            stmt.setInt(1, progress)
                            stmt.setInt(2, target)
                            stmt.setBoolean(3, isCompleted)
                            // Once claimed, do not un-claim
                            stmt.setBoolean(4, existingClaimed || isRewardClaimed)
                            stmt.setObject(5, userUuid)
                            stmt.setString(6, challengeId)
                            stmt.setLong(7, resetTimestamp)
                            stmt.executeUpdate()
                        }
                    } else {
                        val insertSql = """
                            INSERT INTO user_challenge_records (user_id, challenge_id, current_progress, target_count, is_completed, is_reward_claimed, reset_timestamp, updated_at) 
                            VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                        """.trimIndent()
                        conn.prepareStatement(insertSql).use { stmt ->
                            stmt.setObject(1, userUuid)
                            stmt.setString(2, challengeId)
                            stmt.setInt(3, progress)
                            stmt.setInt(4, target)
                            stmt.setBoolean(5, isCompleted)
                            stmt.setBoolean(6, isRewardClaimed)
                            stmt.setLong(7, resetTimestamp)
                            stmt.executeUpdate()
                        }
                    }
                    insertedCount++
                }

                "skill_node" -> {
                    val skillId = item["skill_id"] ?: continue
                    val level = item["level"]?.toIntOrNull() ?: 1
                    val xp = item["xp"]?.toIntOrNull() ?: 0
                    val nextXp = item["next_level_xp"]?.toIntOrNull() ?: 500

                    val checkSkillSql = "SELECT 1 FROM user_skills WHERE user_id = ? AND skill_id = ?"
                    val exists = conn.prepareStatement(checkSkillSql).use { stmt ->
                        stmt.setObject(1, userUuid)
                        stmt.setString(2, skillId)
                        stmt.executeQuery().use { it.next() }
                    }

                    if (exists) {
                        val updateSql = """
                            UPDATE user_skills 
                            SET level = ?, xp = ?, next_level_xp = ?, updated_at = CURRENT_TIMESTAMP 
                            WHERE user_id = ? AND skill_id = ?
                        """.trimIndent()
                        conn.prepareStatement(updateSql).use { stmt ->
                            stmt.setInt(1, level)
                            stmt.setInt(2, xp)
                            stmt.setInt(3, nextXp)
                            stmt.setObject(4, userUuid)
                            stmt.setString(5, skillId)
                            stmt.executeUpdate()
                        }
                    } else {
                        val insertSql = """
                            INSERT INTO user_skills (user_id, skill_id, level, xp, next_level_xp, updated_at) 
                            VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                        """.trimIndent()
                        conn.prepareStatement(insertSql).use { stmt ->
                            stmt.setObject(1, userUuid)
                            stmt.setString(2, skillId)
                            stmt.setInt(3, level)
                            stmt.setInt(4, xp)
                            stmt.setInt(5, nextXp)
                            stmt.executeUpdate()
                        }
                    }
                    insertedCount++
                }
            }
        }

        return SyncResponseDto(
            success = true,
            syncedAt = System.currentTimeMillis(),
            serverMessage = "Synchronized $insertedCount updates for user ${payload.userId}"
        )
    }
}
