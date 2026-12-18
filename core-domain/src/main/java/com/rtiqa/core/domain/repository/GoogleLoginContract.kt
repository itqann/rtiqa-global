package com.rtiqa.core.domain.repository

import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.result.RtiqaResult

/** Kept in memory for a single interactive request; never save to Room or saved instance state. */
data class GoogleLoginChallenge(
    val nonce: String,
    val webClientId: String,
    val expiresAt: Long,
    val sessionRevision: Long
) { override fun toString() = "GoogleLoginChallenge(redacted)" }

interface GoogleLoginContract {
    suspend fun googleAvailable(): Boolean
    suspend fun googleChallenge(): RtiqaResult<GoogleLoginChallenge>
    suspend fun loginWithGoogle(idToken: String, challenge: GoogleLoginChallenge): RtiqaResult<UserProfile>
}
