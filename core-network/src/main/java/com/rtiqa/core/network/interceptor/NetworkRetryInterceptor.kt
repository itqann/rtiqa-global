package com.rtiqa.core.network.interceptor

import com.rtiqa.core.logging.RtiqaLog
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Interceptor that retries requests automatically on transient 5xx server errors or timeouts.
 */
class NetworkRetryInterceptor(
    private val maxRetries: Int = 3,
    private val initialDelayMs: Long = 500L
) : Interceptor {

    private val tag = "NetworkRetry"

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.startsWith("/api/v1/auth/") ||
            (request.method == "POST" && request.header("Idempotency-Key") == null)) {
            return chain.proceed(request)
        }
        for (attempt in 1..maxRetries) {
            try {
                val response = chain.proceed(request)
                // Retrofit still needs to read the body of the final error response.
                if (attempt == maxRetries || !isRetryableStatusCode(response.code)) return response
                response.close()
            } catch (e: IOException) {
                if (attempt == maxRetries || chain.call().isCanceled()) throw e
                RtiqaLog.w(tag, "Retrying after network failure on attempt $attempt")
            }

            try {
                Thread.sleep(initialDelayMs * (1 shl (attempt - 1)))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.io.InterruptedIOException("Network retry interrupted")
            }
        }
        throw IOException("No network attempts configured")
    }

    private fun isRetryableStatusCode(code: Int): Boolean {
        return code in 500..599 || code == 429
    }
}
