package com.rtiqa.core.network.interceptor
import com.rtiqa.core.network.session.RestSessionStore
import okhttp3.Interceptor
import okhttp3.Response
class RestAuthInterceptor(private val sessionStore: RestSessionStore) : Interceptor {
    companion object {
        const val NO_AUTH_HEADER = "X-No-Auth"
        val expiredSession = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    }
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val anonymous = originalRequest.url.encodedPath in setOf(
            "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/reset-password",
            "/api/v1/auth/confirm", "/api/v1/auth/resend", "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password", "/api/v1/auth/recover/complete",
            "/api/v1/auth/google/config", "/api/v1/auth/google/challenge", "/api/v1/auth/google"
        )
        if (anonymous || originalRequest.header(NO_AUTH_HEADER) != null) {
            val newRequest = originalRequest.newBuilder().removeHeader(NO_AUTH_HEADER)
                .removeHeader("Authorization").removeHeader("X-Tenant-Id").header("X-No-Tenant", "1")
                .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag()).build()
            return chain.proceed(newRequest)
        }
        val requestBuilder = originalRequest.newBuilder().header("Accept", "application/json").header("Content-Type", "application/json")
            .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
        val (token, sessionId, org) = synchronized(sessionStore) {
            Triple(sessionStore.getSessionToken(), sessionStore.getSessionId(), sessionStore.getActiveOrganizationId())
        }
        // A queued request may wait in OkHttp while the device changes accounts.
        // Compare against the same snapshot used to construct the bearer.
        val expected = originalRequest.tag(com.rtiqa.core.network.api.GameSyncSession::class.java)
        if (expected != null && (expected.id != sessionId || token.isNullOrBlank())) {
            throw java.io.IOException("Game sync session expired before dispatch")
        }
        val tutor = originalRequest.tag(com.rtiqa.core.network.api.TutorSession::class.java)
        if (tutor != null && (tutor.id != sessionId || tutor.org != org || token.isNullOrBlank())) {
            throw java.io.IOException("Tutor session changed before dispatch")
        }
        requestBuilder.removeHeader("Authorization")
        if (!token.isNullOrBlank()) requestBuilder.header("Authorization", "Bearer $token")
        // The tenant interceptor consumes this tag from the same generation as the bearer.
        requestBuilder.tag(TenantSnapshot::class.java, TenantSnapshot(org))
        val response = chain.proceed(requestBuilder.build())
        if (sessionId != sessionStore.getSessionId() ||
            (tutor != null && tutor.org != sessionStore.getActiveOrganizationId())) {
            response.close()
            throw java.io.IOException("Session changed during request")
        }
        if (response.code == 401 && token != null && sessionId != null &&
            sessionId == sessionStore.getSessionId() && token == sessionStore.getSessionToken()) {
            expiredSession.value = sessionId
        }
        return response
    }
}

internal class TenantSnapshot(val org: String?)
