package com.rtiqa.backend.auth

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class LoginRequest(
    val email: String,
    val password: String? = null,
    val passwordHash: String? = null
) { override fun toString() = "LoginRequest(redacted)" }

@Serializable
data class LoginResponse(
    val token: String,
    val refresh_token: String,
    val user: UserDto,
    val organization_id: String? = null
) { override fun toString() = "LoginResponse(redacted)" }

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String? = null,
    val passwordHash: String? = null,
    val name: String? = null,
    val full_name: String? = null
) { override fun toString() = "RegisterRequest(redacted)" }

@Serializable
data class ConfirmationPending(val confirmationRequired: Boolean)

@Serializable
data class Confirmation(val email: String, val code: String) {
    override fun toString() = "Confirmation(redacted)"
}

@Serializable
data class RefreshRequest(val refresh_token: String) {
    override fun toString() = "RefreshRequest(redacted)"
}

@Serializable
data class DisplayName(val name: String)

@Serializable
data class AuthErrorResponse(
    val status: Int,
    val message: String
)

@Serializable
data class LogoutResponse(
    val message: String,
    val status: Int = 200
)

@Serializable
data class PasswordResetRequest(
    val email: String
)

@Serializable
data class PasswordResetResponse(
    val message: String,
    val status: Int = 200
)

@Serializable
data class SupabaseRecoverRequestBody(
    val email: String
)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val role: String = "",
    val full_name: String? = null,
    val name: String? = null,
    val streakCount: Int = 1,
    val totalXp: Int = 0,
    val coins: Int = 0
)

// Supabase REST response models
@Serializable
data class SupabaseSignUpRequestBody(
    val email: String,
    val password: String,
    val data: Map<String, String>? = null
) { override fun toString() = "SupabaseSignUpRequestBody(redacted)" }

@Serializable
data class SupabaseAuthResponse(
    val access_token: String? = null,
    val token_type: String? = null,
    val expires_in: Int? = null,
    val refresh_token: String? = null,
    val user: SupabaseUser? = null,
    val id: String? = null,
    val email: String? = null
) { override fun toString() = "SupabaseAuthResponse(redacted)" }

@Serializable
data class SupabaseTokenResponse(
    val access_token: String,
    val token_type: String,
    val expires_in: Int,
    val refresh_token: String,
    val user: SupabaseUser
) { override fun toString() = "SupabaseTokenResponse(redacted)" }

@Serializable
data class SupabaseUser(
    val id: String,
    val email: String? = null,
    val user_metadata: Map<String, JsonElement>? = null,
    val email_confirmed_at: String? = null,
    val is_anonymous: Boolean = false
) { override fun toString() = "SupabaseUser(redacted)" }

@Serializable
data class SupabaseErrorResponse(
    val error: String? = null,
    val error_code: String? = null,
    val msg: String? = null
)

internal fun validEmail(raw: String): Boolean {
    val email = raw.trim()
    return email.length in 3..254 && email.substringBefore('@').length <= 64 &&
        email.matches(Regex("""[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+""")) && email.none(Char::isISOControl)
}

internal fun validName(name: String) = name.trim().length in 2..80 &&
    name.none { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }

internal fun SupabaseUser.displayLabel() = (user_metadata?.get("display_name")
    as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf(::validName)

internal fun SupabaseTokenResponse.confirmedFor(email: String?): Boolean =
    token_type.equals("bearer", true) && access_token.isNotBlank() && refresh_token.isNotBlank() &&
        expires_in in 1..86400 && !user.is_anonymous && user.id.isNotBlank() &&
        !user.email_confirmed_at.isNullOrBlank() && !user.email.isNullOrBlank() &&
        (email == null || user.email.equals(email, ignoreCase = true))
