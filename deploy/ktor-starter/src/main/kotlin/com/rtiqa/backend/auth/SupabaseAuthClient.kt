package com.rtiqa.backend.auth

import com.rtiqa.backend.config.SupabaseConfig
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json

internal enum class AuthIssue { INVALID, PENDING, DUPLICATE, THROTTLED, UNAVAILABLE, PASSWORD }
internal class AuthFailure(val issue: AuthIssue) : Exception(issue.name)

open class SupabaseAuthClient(private val config: SupabaseConfig) {
    private val client = HttpClient(CIO) {
        followRedirects = false
        install(io.ktor.client.plugins.HttpTimeout) {
            connectTimeoutMillis = 4000
            requestTimeoutMillis = 10000
        }
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = false
            })
        }
    }

    fun close() = client.close()

    // Do not propagate upstream error strings, identifiers or provider response bodies.
    private suspend fun <T> exchange(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: AuthFailure) {
        Result.failure(failure)
    } catch (_: Exception) {
        Result.failure(AuthFailure(AuthIssue.UNAVAILABLE))
    }

    private suspend fun send(path: String, token: String? = null, configure: HttpRequestBuilder.() -> Unit): HttpResponse {
        val response = client.request("${config.url}/auth/v1/$path") {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            header("apikey", config.publishableKey)
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            configure()
        }
        if (response.status.isSuccess()) return response
        val code = try { response.body<SupabaseErrorResponse>().error_code }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        throw AuthFailure(when {
            response.status.value >= 500 || response.status.value in 300..399 -> AuthIssue.UNAVAILABLE
            response.status.value == 429 || code in setOf("over_request_rate_limit", "over_email_send_rate_limit") -> AuthIssue.THROTTLED
            code == "email_not_confirmed" -> AuthIssue.PENDING
            code in setOf("user_already_exists", "email_exists", "user_not_found") -> AuthIssue.DUPLICATE
            code in setOf("weak_password", "same_password") -> AuthIssue.PASSWORD
            response.status.value == 401 && token == null && code == null -> AuthIssue.UNAVAILABLE
            else -> AuthIssue.INVALID
        })
    }

    open suspend fun login(request: LoginRequest): Result<SupabaseTokenResponse> = exchange {
        val password = request.password ?: request.passwordHash
        if (password.isNullOrBlank()) throw AuthFailure(AuthIssue.INVALID)
        send("token?grant_type=password") {
            setBody(mapOf("email" to request.email.trim(), "password" to password))
        }.body()
    }

    /** Public provider settings: no service-role credential or Auth management token is needed. */
    internal suspend fun googleProviderEnabled(): Boolean = exchange {
        val response = send("settings") { method = HttpMethod.Get }
        val settings = response.body<kotlinx.serialization.json.JsonObject>()
        val external = settings["external"] as? kotlinx.serialization.json.JsonObject
        external?.get("google") == kotlinx.serialization.json.JsonPrimitive(true)
    }.getOrDefault(false)

    /** Native Google ID token and raw nonce; Supabase independently validates the grant. */
    open suspend fun loginWithGoogle(idToken: String, nonce: String): Result<SupabaseTokenResponse> = exchange {
        send("token?grant_type=id_token") {
            setBody(mapOf("provider" to "google", "id_token" to idToken, "nonce" to nonce))
        }.body()
    }

    open suspend fun register(request: RegisterRequest): Result<SupabaseAuthResponse> = exchange {
        val password = request.password ?: request.passwordHash ?: throw AuthFailure(AuthIssue.INVALID)
        val name = (request.name ?: request.full_name).orEmpty().trim()
        send("signup") {
            setBody(SupabaseSignUpRequestBody(request.email.trim(), password, mapOf("name" to name, "full_name" to name)))
        }.body()
    }

    open suspend fun renew(token: String): Result<SupabaseTokenResponse> = exchange {
        send("token?grant_type=refresh_token") { setBody(mapOf("refresh_token" to token)) }.body()
    }

    open suspend fun logout(token: String): Result<Unit> = exchange {
        send("logout?scope=local", token) {}
        Unit
    }

    open suspend fun revokeAll(token: String): Result<Unit> = exchange {
        send("logout?scope=global", token) {}
        Unit
    }

    open suspend fun resend(email: String): Result<Unit> = exchange {
        send("resend") { setBody(mapOf("type" to "signup", "email" to email.trim())) }
        Unit
    }

    open suspend fun resetPassword(email: String): Result<Unit> = exchange {
        send("recover") { setBody(SupabaseRecoverRequestBody(email.trim())) }
        Unit
    }

    open suspend fun updateName(token: String, subject: String, name: String): Result<Unit> = exchange {
        // Only a display label. All authorization remains in Postgres.
        val result = send("user", token) {
            method = HttpMethod.Put
            setBody(mapOf("data" to mapOf("display_name" to name)))
        }.body<SupabaseUser>()
        if (result.id != subject || result.displayLabel() != name) throw AuthFailure(AuthIssue.UNAVAILABLE)
    }

    private suspend fun verify(email: String, code: String, type: String): SupabaseTokenResponse {
        val grant = send("verify") {
            setBody(mapOf("type" to type, "email" to email.trim(), "token" to code))
        }.body<SupabaseTokenResponse>()
        if (!grant.confirmedFor(email.trim())) {
            if (grant.access_token.isNotBlank()) logout(grant.access_token)
            throw AuthFailure(AuthIssue.INVALID)
        }
        return grant
    }

    open suspend fun confirm(input: Confirmation): Result<Unit> = exchange {
        val grant = verify(input.email, input.code, "signup")
        // A signup OTP confirms the mailbox only. Never return the temporary grant.
        logout(grant.access_token).getOrThrow()
    }

    open suspend fun recover(input: Recovery): Result<Unit> = exchange {
        if (!input.valid()) throw AuthFailure(AuthIssue.INVALID)
        val grant = verify(input.email, input.code, "recovery")
        var changed = false
        try {
            send("user", grant.access_token) {
                method = HttpMethod.Put
                setBody(mapOf("password" to input.password))
            }
            changed = true
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                if (changed) revokeAll(grant.access_token).getOrThrow() else logout(grant.access_token)
            }
        }
    }
}
