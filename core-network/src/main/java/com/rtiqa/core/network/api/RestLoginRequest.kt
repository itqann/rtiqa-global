package com.rtiqa.core.network.api
import com.squareup.moshi.JsonClass
@JsonClass(generateAdapter = false)
data class RestLoginRequest(
    val email: String,
    val password: String? = null,
    val auth_token: String? = null
) { override fun toString() = "RestLoginRequest(redacted)" }
@JsonClass(generateAdapter = false)
data class RestLoginResponse(
    val token: String,
    val user: RestUserDto,
    val organization_id: String?
) { override fun toString() = "RestLoginResponse(redacted)" }
@JsonClass(generateAdapter = false)
data class RestUserDto(
    val id: String,
    val email: String,
    val role: String,
    val full_name: String?
)
@JsonClass(generateAdapter = false)
data class RestCourseDto(
    val id: String,
    val title: String,
    val description: String?,
    val is_published: Boolean
)
