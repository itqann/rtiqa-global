package com.rtiqa.core.network.interceptor
import com.rtiqa.core.network.session.RestSessionStore
import okhttp3.Interceptor
import okhttp3.Response
class RestTenantInterceptor(private val sessionStore: RestSessionStore) : Interceptor {
    companion object {
        const val HEADER_TENANT_ID = "X-Tenant-Id"
        const val NO_TENANT_HEADER = "X-No-Tenant"
    }
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        if (originalRequest.header(NO_TENANT_HEADER) != null) {
            val newRequest = originalRequest.newBuilder().removeHeader(NO_TENANT_HEADER).build()
            return chain.proceed(newRequest)
        }
        val requestBuilder = originalRequest.newBuilder()
        val snapshot = originalRequest.tag(TenantSnapshot::class.java)
        val tenantId = if (snapshot == null) sessionStore.getActiveOrganizationId() else snapshot.org
        requestBuilder.removeHeader(HEADER_TENANT_ID)
        if (!tenantId.isNullOrBlank()) requestBuilder.header(HEADER_TENANT_ID, tenantId)
        return chain.proceed(requestBuilder.build())
    }
}
