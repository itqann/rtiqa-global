package com.rtiqa.core.network.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT

interface IdentityApi {
    @POST("api/v1/auth/reset-password")
    suspend fun resetPassword(@Body data: Map<String, String>): Response<Unit>

    @POST("api/v1/auth/recover/complete")
    suspend fun completeRecovery(@Body data: Map<String, String>): Response<Unit>

    @POST("api/v1/auth/logout")
    suspend fun logout(): Response<Unit>

    @POST("api/v1/auth/resend")
    suspend fun resend(@Body data: Map<String, String>): Response<Unit>

    @POST("api/v1/auth/confirm")
    suspend fun confirm(@Body data: Map<String, String>): Response<Unit>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body data: Map<String, String>): Response<AuthResponseDto>

    @GET("api/v1/auth/me")
    suspend fun me(): Response<Map<String, String>>

    @PUT("api/v1/auth/profile")
    suspend fun updateName(@Body data: Map<String, String>): Response<Unit>

    @POST("api/v1/auth/logout?scope=global")
    suspend fun logoutEverywhere(): Response<Unit>
}
