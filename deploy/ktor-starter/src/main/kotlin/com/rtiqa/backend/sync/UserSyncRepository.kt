package com.rtiqa.backend.sync

import com.rtiqa.backend.database.ReleaseSchema
import java.sql.Connection
import java.util.UUID

class UserSyncRepository {

    fun getUserProfile(conn: Connection, userId: UUID): UserProfileResponseDto? {
        val profileSql = """
            SELECT id, email, name, avatar_url, level_xp, streak_days, ${ReleaseSchema.profileCoins}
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
                        childSafety = null,
                        coins = rs.getInt("coins")
                    )
                }
            }
        }

        if (profile == null) {
            return null
        }

        val childSafetySql = """
            SELECT is_child_mode, parent_consent_verified, max_daily_minutes, content_filter_level 
            FROM effective_safety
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
}
