package com.rtiqa.core.network.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

data class GoogleAvailabilityDto(val enabled: Boolean)
data class GoogleChallengeDto(val nonce: String, val expires_at: Long, val web_client_id: String) {
    override fun toString() = "GoogleChallengeDto(redacted)"
}
data class GoogleLoginRequestDto(val id_token: String, val nonce: String) {
    override fun toString() = "GoogleLoginRequestDto(redacted)"
}

interface GoogleIdentityApi {
    @GET("api/v1/auth/google/config")
    suspend fun availability(): Response<GoogleAvailabilityDto>

    @POST("api/v1/auth/google/challenge")
    suspend fun challenge(): Response<GoogleChallengeDto>

    @POST("api/v1/auth/google")
    suspend fun login(@Body request: GoogleLoginRequestDto): Response<AuthResponseDto>
}
