package com.rtiqa.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.rtiqa.mobile.data.local.entity.MathRoundDraftEntity

@Dao
interface MathRoundDraftDao {
    @Query("SELECT * FROM math_round_drafts WHERE ownerUserId = :owner AND difficulty = :difficulty AND ageGroup = :ageGroup")
    suspend fun load(owner: String, difficulty: String, ageGroup: String): MathRoundDraftEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(draft: MathRoundDraftEntity): Long

    @Query("""
        UPDATE math_round_drafts SET revision = :newRevision, payloadJson = :payload
        WHERE ownerUserId = :owner AND difficulty = :difficulty AND ageGroup = :ageGroup
          AND sessionId = :sessionId AND revision = :oldRevision
    """)
    suspend fun update(owner: String, difficulty: String, ageGroup: String, sessionId: String,
        oldRevision: Long, newRevision: Long, payload: String): Int

    @Query("""
        DELETE FROM math_round_drafts WHERE ownerUserId = :owner AND difficulty = :difficulty AND ageGroup = :ageGroup
          AND sessionId = :sessionId AND revision = :revision
    """)
    suspend fun delete(owner: String, difficulty: String, ageGroup: String, sessionId: String, revision: Long): Int
}
