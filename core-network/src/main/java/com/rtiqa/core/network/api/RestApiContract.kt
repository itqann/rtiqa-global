package com.rtiqa.core.network.api
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
interface RestApiContract {
    @POST("api/v1/user/requests/{action}")
    suspend fun requestPrivacyReview(@Path("action") action: String)
    @POST("api/v1/auth/login")
    suspend fun login(@Body request: RestLoginRequest): RestLoginResponse
    
    @POST("api/v1/auth/reset-password")
    suspend fun resetPassword(@Body request: Map<String, String>)

    @POST("api/v1/auth/recover/complete")
    suspend fun completeRecovery(@Body request: Map<String, String>)

    @POST("api/v1/auth/logout")
    suspend fun logout()

    @GET("api/v1/users/{id}")
    suspend fun getUserProfile(@Path("id") userId: String): RestUserDto
    
    @GET("api/v1/courses")
    suspend fun getCourses(): List<RestCourseDto>
}
