package com.rtiqa.backend.auth

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.Json
import io.ktor.utils.io.core.readText
import kotlinx.coroutines.CancellationException
import com.rtiqa.backend.database.SessionProfile

private val json = Json { ignoreUnknownKeys = false }

private suspend inline fun <reified T> ApplicationCall.input(): T? {
    if (!request.contentType().match(ContentType.Application.Json)) return null
    return try {
        val bytes = receiveChannel().readRemaining(8193L)
        if (bytes.remaining > 8192) return null
        json.decodeFromString<T>(bytes.readText())
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

private suspend fun ApplicationCall.bad(message: String) =
    respond(HttpStatusCode.BadRequest, AuthErrorResponse(400, message))

private fun Result<*>.issue() = (exceptionOrNull() as? AuthFailure)?.issue

private suspend fun ApplicationCall.problem(result: Result<*>, fallback: HttpStatusCode, message: String) {
    val status = when (result.issue()) {
        AuthIssue.UNAVAILABLE -> HttpStatusCode.ServiceUnavailable
        AuthIssue.THROTTLED -> HttpStatusCode.TooManyRequests
        AuthIssue.PASSWORD -> HttpStatusCode.UnprocessableEntity
        AuthIssue.PENDING -> HttpStatusCode.Forbidden
        else -> fallback
    }
    respond(status, AuthErrorResponse(status.value, if (status == fallback) message else status.description))
}

private suspend fun ApplicationCall.confirmationResult(result: Result<*>) {
    if (result.isSuccess || result.issue() == AuthIssue.DUPLICATE) {
        respond(HttpStatusCode.Accepted, ConfirmationPending(true))
    } else problem(result, HttpStatusCode.BadRequest, "Registration failed")
}

fun Route.authRoutes(
    authClient: SupabaseAuthClient,
    startSession: suspend (String, String, String) -> SessionProfile = com.rtiqa.backend.database.DatabaseFactory::startSession,
    validateGrant: suspend (SupabaseTokenResponse) -> Boolean = { false }
) {
    authRoutes(authClient, startSession, null, validateGrant)
}

internal fun Route.authRoutes(
    authClient: SupabaseAuthClient,
    startSession: suspend (String, String, String) -> SessionProfile,
    google: GoogleSignInResolver?,
    validateGrant: suspend (SupabaseTokenResponse) -> Boolean
) {
    val budget = AuthBudget()
    val googleBudget = AuthBudget()
    suspend fun ApplicationCall.issue(result: Result<SupabaseTokenResponse>, email: String?, googleDigest: String? = null) {
        val grant = result.getOrNull() ?: return problem(result, HttpStatusCode.Unauthorized, "Invalid login credentials")
        if (!grant.confirmedFor(email)) {
            if (grant.access_token.isNotBlank()) authClient.logout(grant.access_token)
            return respond(HttpStatusCode.Unauthorized)
        }
        val account = grant.user
        val address = requireNotNull(account.email)
        val metadata = account.user_metadata
        val name = sequenceOf("name", "full_name").mapNotNull {
            (metadata?.get(it) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf(::validName)
        }.firstOrNull() ?: address.substringBefore("@")
        val profile = try {
            if (!validateGrant(grant) || (googleDigest != null &&
                    com.auth0.jwt.JWT.decode(grant.access_token).getClaim("rtiqa_google_session").asString() != googleDigest)) {
                authClient.logout(grant.access_token)
                return respond(HttpStatusCode.Unauthorized)
            }
            startSession(account.id, address, name)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            authClient.logout(grant.access_token)
            return respond(HttpStatusCode.ServiceUnavailable)
        }
        val label = account.displayLabel() ?: profile.name
        respond(HttpStatusCode.OK, LoginResponse(grant.access_token, grant.refresh_token,
            UserDto(account.id, address, full_name = label, name = label,
                streakCount = profile.streak, totalXp = profile.xp, coins = profile.coins), profile.organizationId))
    }

    route("/api/v1/auth") {
        intercept(ApplicationCallPipeline.Plugins) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if ((call.request.contentLength() ?: 0L) > 8192L) {
                call.respond(HttpStatusCode.PayloadTooLarge)
                finish()
            }
        }
        post("/recover/complete") {
            val input = call.input<Recovery>()
            when {
                input == null || !input.valid() -> call.respond(HttpStatusCode.BadRequest)
                !budget.accept("verify", input.email) -> call.respond(HttpStatusCode.TooManyRequests)
                else -> {
                    val result = authClient.recover(input)
                    if (result.isSuccess) call.respond(HttpStatusCode.NoContent)
                    else call.problem(result, HttpStatusCode.BadRequest, "Invalid or expired code")
                }
            }
        }

        get("/google/config") {
            call.respond(GoogleAvailability(google?.resolve() != null))
        }

        post("/google/challenge") {
            // Shared DB caps outstanding challenges; this budget additionally caps each instance.
            if (!googleBudget.accept("google-challenge", java.util.UUID.randomUUID().toString()))
                return@post call.respond(HttpStatusCode.TooManyRequests)
            val service = google?.resolve() ?: return@post call.respond(HttpStatusCode.ServiceUnavailable)
            try {
                val challenge = service.challenge() ?: return@post call.respond(HttpStatusCode.TooManyRequests)
                call.respond(challenge)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { call.respond(HttpStatusCode.ServiceUnavailable) }
        }

        post("/google") {
            val service = google?.resolve() ?: return@post call.respond(HttpStatusCode.ServiceUnavailable)
            val request = call.input<GoogleLoginRequest>() ?: return@post call.bad("Invalid Google sign-in")
            if (!GoogleNonce.valid(request.nonce) || request.id_token.length !in 64..6144 ||
                request.id_token.any { it.isWhitespace() || it.isISOControl() })
                return@post call.bad("Invalid Google sign-in")
            if (!googleBudget.accept("google-login", request.nonce))
                return@post call.respond(HttpStatusCode.TooManyRequests)
            val exchanged = try { service.login(request) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { return@post call.respond(HttpStatusCode.ServiceUnavailable) }
            call.issue(exchanged.result, exchanged.email, exchanged.digest)
        }

        post("/login") {
            val input = call.input<LoginRequest>() ?: return@post call.bad("Malformed login request")
            val password = input.password ?: input.passwordHash
            if (!validEmail(input.email) || password.isNullOrBlank() ||
                (input.password != null && input.passwordHash != null)) {
                return@post call.bad("Email and password are required")
            }
            if (!budget.accept("login", input.email)) return@post call.respond(HttpStatusCode.TooManyRequests)
            call.issue(authClient.login(input), input.email.trim())
        }

        post("/refresh") {
            val input = call.input<RefreshRequest>() ?: return@post call.bad("Invalid refresh request")
            if (input.refresh_token.length !in 8..2048 || input.refresh_token.any(Char::isWhitespace)) {
                return@post call.respond(HttpStatusCode.Unauthorized)
            }
            if (!budget.accept("refresh", input.refresh_token)) return@post call.respond(HttpStatusCode.TooManyRequests)
            call.issue(authClient.renew(input.refresh_token), null)
        }

        post("/register") {
            val input = call.input<RegisterRequest>() ?: return@post call.bad("Malformed registration request")
            val password = input.password ?: input.passwordHash
            val name = (input.name ?: input.full_name).orEmpty().trim()
            if (!validEmail(input.email) || password.isNullOrBlank() ||
                (input.password != null && input.passwordHash != null)) {
                return@post call.bad("Email and password are required")
            }
            if (!validName(name) || password.length !in 12..128 || password.toByteArray().size > 72 ||
                !password.any(Char::isLetter) || !password.any(Char::isDigit)) return@post call.bad("Invalid registration")
            if (!budget.accept("register", input.email)) return@post call.respond(HttpStatusCode.TooManyRequests)
            val result = authClient.register(input)
            val token = result.getOrNull()?.access_token
            if (!token.isNullOrBlank()) {
                // Configuration drift must not turn signup into a login.
                authClient.logout(token)
                return@post call.respond(HttpStatusCode.ServiceUnavailable)
            }
            call.confirmationResult(result)
        }

        post("/resend") {
            val request = call.input<PasswordResetRequest>() ?: return@post call.bad("Invalid email")
            if (!validEmail(request.email)) return@post call.bad("Invalid email")
            if (!budget.accept("resend", request.email)) return@post call.respond(HttpStatusCode.TooManyRequests)
            call.confirmationResult(authClient.resend(request.email))
        }

        post("/confirm") {
            val request = call.input<Confirmation>() ?: return@post call.bad("Invalid confirmation")
            if (!validEmail(request.email) || !request.code.matches(Regex("[0-9]{6,10}"))) {
                return@post call.bad("Invalid confirmation")
            }
            if (!budget.accept("verify", request.email)) return@post call.respond(HttpStatusCode.TooManyRequests)
            val result = authClient.confirm(request)
            if (result.isSuccess) call.respond(HttpStatusCode.NoContent)
            else call.problem(result, HttpStatusCode.BadRequest, "Invalid or expired code")
        }

        post("/reset-password") {
            handlePasswordReset(call, authClient, budget)
        }

        post("/forgot-password") {
            handlePasswordReset(call, authClient, budget)
        }

        authenticate("auth-jwt") {
            get("/me") {
                val principal = call.principal<JWTPrincipal>()
                val userId = principal?.payload?.subject
                val email = principal?.payload?.getClaim("email")?.asString()

                if (userId != null) {
                    call.respond(HttpStatusCode.OK, mapOf(
                        "user_id" to userId,
                        "email" to (email ?: "unknown")
                    ))
                } else {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("status" to 401, "message" to "Invalid token structure"))
                }
            }

            put("/profile") {
                val subject = call.principal<JWTPrincipal>()?.payload?.subject ?: return@put call.respond(HttpStatusCode.Unauthorized)
                val token = call.request.header(HttpHeaders.Authorization)?.substringAfter(' ', "")?.trim().orEmpty()
                if (token.isBlank()) return@put call.respond(HttpStatusCode.Unauthorized)
                val input = call.input<DisplayName>()
                if (input == null || !validName(input.name)) return@put call.bad("Invalid display name")
                if (!budget.accept("name", subject)) return@put call.respond(HttpStatusCode.TooManyRequests)
                val result = authClient.updateName(token, subject, input.name.trim())
                if (result.isSuccess) call.respond(HttpStatusCode.NoContent)
                else call.problem(result, HttpStatusCode.BadRequest, "Profile update failed")
            }

            post("/logout") {
                val authHeader = call.request.header(HttpHeaders.Authorization)
                val token = authHeader?.removePrefix("Bearer ")?.trim()
                if (token.isNullOrBlank()) {
                    call.respond(HttpStatusCode.Unauthorized, AuthErrorResponse(401, "Missing or invalid token"))
                    return@post
                }

                val result = when (call.request.queryParameters["scope"]) {
                    "global" -> authClient.revokeAll(token)
                    "local", null -> authClient.logout(token)
                    else -> return@post call.bad("Invalid logout scope")
                }

                if (result.isSuccess) {
                    call.respond(HttpStatusCode.OK, LogoutResponse(message = "Successfully logged out"))
                } else {
                    call.problem(result, HttpStatusCode.BadRequest, "Logout failed")
                }
            }
        }
    }
}

private suspend fun handlePasswordReset(call: ApplicationCall, authClient: SupabaseAuthClient, budget: AuthBudget) {
    val request = call.input<PasswordResetRequest>() ?: return call.bad("Malformed password reset request")
    if (!validEmail(request.email)) return call.bad("Valid email is required")
    if (!budget.accept("recover", request.email)) return call.respond(HttpStatusCode.TooManyRequests)
    val result = authClient.resetPassword(request.email.trim())
    if (result.isSuccess || result.issue() == AuthIssue.DUPLICATE) {
        call.respond(HttpStatusCode.OK, PasswordResetResponse("If an account exists with this email, password reset instructions have been sent"))
    } else call.problem(result, HttpStatusCode.BadRequest, "Password reset failed")
}
