package com.rtiqa.mobile.data.local.entity

import androidx.room.Entity

/** One private checkpoint per account, difficulty and age group. */
@Entity(tableName = "math_round_drafts", primaryKeys = ["ownerUserId", "difficulty", "ageGroup"])
data class MathRoundDraftEntity(
    val ownerUserId: String,
    val difficulty: String,
    val ageGroup: String,
    val sessionId: String,
    val revision: Long,
    val payloadJson: String
)
