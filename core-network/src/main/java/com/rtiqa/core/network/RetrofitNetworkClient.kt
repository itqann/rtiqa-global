package com.rtiqa.core.network

import com.rtiqa.core.network.api.LogicCupApi
import com.rtiqa.core.network.api.RtiqaApiService
import com.rtiqa.core.network.interceptor.AuthInterceptor
import com.rtiqa.core.network.interceptor.NetworkRetryInterceptor
import com.rtiqa.core.security.SecurityManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Factory class for creating configured Retrofit and OkHttpClient instances.
 */
object RetrofitNetworkClient {
    private val DEFAULT_BASE_URL = BuildConfig.API_URL
    private const val CONNECT_TIMEOUT_SECONDS = 30L
    private const val READ_TIMEOUT_SECONDS = 30L

    fun createMoshi(): Moshi {
        return Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    fun createOkHttpClient(
        securityManager: SecurityManager,
        sessionStore: com.rtiqa.core.network.session.RestSessionStore,
        isDebug: Boolean = false
    ): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (isDebug) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
            redactHeader("Authorization")
            redactHeader("X-Tenant-Id")
        }

        return OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor(com.rtiqa.core.network.interceptor.RestAuthInterceptor(sessionStore))
            .addInterceptor(com.rtiqa.core.network.interceptor.RestTenantInterceptor(sessionStore))
            .addInterceptor(NetworkRetryInterceptor())
            .addInterceptor(loggingInterceptor)
            .build()
    }

    fun identity(client: OkHttpClient): com.rtiqa.core.network.api.IdentityApi =
        Retrofit.Builder().baseUrl(DEFAULT_BASE_URL)
            .client(client.newBuilder().retryOnConnectionFailure(false).build())
            .addConverterFactory(MoshiConverterFactory.create(createMoshi())).build()
            .create(com.rtiqa.core.network.api.IdentityApi::class.java)

    fun googleIdentity(client: OkHttpClient): com.rtiqa.core.network.api.GoogleIdentityApi =
        Retrofit.Builder().baseUrl(DEFAULT_BASE_URL)
            .client(client.newBuilder().retryOnConnectionFailure(false).build())
            .addConverterFactory(MoshiConverterFactory.create(createMoshi())).build()
            .create(com.rtiqa.core.network.api.GoogleIdentityApi::class.java)

    @Volatile
    var activeApiService: RtiqaApiService? = null
        private set

    @Volatile
    var activeLogicCupApi: LogicCupApi? = null
        private set

    fun createApiService(
        okHttpClient: OkHttpClient,
        moshi: Moshi = createMoshi(),
        baseUrl: String = DEFAULT_BASE_URL
    ): RtiqaApiService {
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        val service = retrofit.create(RtiqaApiService::class.java)
        activeLogicCupApi = retrofit.create(LogicCupApi::class.java)
        activeApiService = service
        return service
    }
}
