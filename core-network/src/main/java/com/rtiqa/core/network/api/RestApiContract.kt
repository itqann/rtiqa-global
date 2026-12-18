package com.rtiqa.core.network.api
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
interface RestApiContract {
    @POST("api/v1/user/requests/{action}")
    suspend fun requestPrivacyReview(@Path("action") action: String)

    @GET("api/v1/users/{id}")
    suspend fun getUserProfile(@Path("id") userId: String): RestUserDto

    @GET("api/v1/courses")
    suspend fun getCourses(): List<RestCourseDto>
}
