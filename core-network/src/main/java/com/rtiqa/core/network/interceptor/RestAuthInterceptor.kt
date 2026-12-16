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
            "/api/v1/auth/forgot-password", "/api/v1/auth/recover/complete"
        )
        if (anonymous || originalRequest.header(NO_AUTH_HEADER) != null) {
            val newRequest = originalRequest.newBuilder().removeHeader(NO_AUTH_HEADER)
                .removeHeader("Authorization").header("X-No-Tenant", "1")
                .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag()).build()
            return chain.proceed(newRequest)
        }
        val requestBuilder = originalRequest.newBuilder().header("Accept", "application/json").header("Content-Type", "application/json")
            .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
        val token = sessionStore.getSessionToken()
        if (!token.isNullOrBlank()) requestBuilder.header("Authorization", "Bearer $token")
        val sessionId = sessionStore.getSessionId()
        val response = chain.proceed(requestBuilder.build())
        if (response.code == 401 && token != null && sessionId != null &&
            sessionId == sessionStore.getSessionId() && token == sessionStore.getSessionToken()) {
            expiredSession.value = sessionId
        }
        return response
    }
}
