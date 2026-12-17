package com.rtiqa.core.data.remote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rtiqa.core.data.datastore.RtiqaPreferencesDataStore
import com.rtiqa.core.data.repository.AuthRepositoryImpl
import com.rtiqa.core.database.RtiqaDatabase
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.network.RetrofitNetworkClient
import com.rtiqa.core.network.api.IdentityApi
import com.rtiqa.core.network.session.RestSessionStoreImpl
import com.rtiqa.core.security.SecurityManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

@RunWith(RobolectricTestRunner::class)
class NodeAuthDataSourceImplTest {
    private val mockWebServer = MockWebServer()
    private lateinit var db: RtiqaDatabase
    private lateinit var store: RestSessionStoreImpl
    private lateinit var accounts: AuthRepositoryImpl
    private lateinit var dataSource: NodeAuthDataSourceImpl
    private val token: String by lazy {
        val expiry = System.currentTimeMillis() / 1000 + 3600
        val claims = """{"sub":"user123","exp":$expiry,"session_id":"12345678-1111-4111-8111-111111111111"}"""
        "header." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toByteArray()) + ".sig"
    }

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, RtiqaDatabase::class.java).build()
        val vault = object : SecurityManager {
            private val items = java.util.concurrent.ConcurrentHashMap<String, String>()
            override fun putEncryptedString(key: String, value: String) { items[key] = value }
            override fun getEncryptedString(key: String, defaultValue: String?) = items[key] ?: defaultValue
            override fun removeKey(key: String) { items.remove(key) }
            override fun clearAll() = items.clear()
        }
        mockWebServer.start()
        store = RestSessionStoreImpl(vault)
        val http = RetrofitNetworkClient.createOkHttpClient(vault, store)
        val base = mockWebServer.url("/").toString()
        val api = RetrofitNetworkClient.createApiService(http, baseUrl = base)
        val identity = Retrofit.Builder().baseUrl(base).client(http)
            .addConverterFactory(MoshiConverterFactory.create(RetrofitNetworkClient.createMoshi()))
            .build().create(IdentityApi::class.java)
        accounts = AuthRepositoryImpl(db, api, db.userProfileDao(), RtiqaPreferencesDataStore(context),
            vault, store, Mutex(), identity)
        dataSource = NodeAuthDataSourceImpl(accounts)
    }

    @After fun tearDown() {
        db.close()
        mockWebServer.shutdown()
    }

    private fun grant() = MockResponse().setBody("""
        {"token":"$token","refresh_token":"rotate-me","organization_id":"org_456",
        "user":{"id":"user123","email":"test@example.com","role":"student",
        "name":"Test User","full_name":"Test User","streakCount":0,"totalXp":0}}
    """.trimIndent())

    @Test fun pendingSignupHasNoLocalIdentity() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(202).setBody("""{"confirmationRequired":true}"""))
        val result = dataSource.register("Test User", "test@example.com", "testPassword123")
        assertTrue(result is RtiqaResult.Success && result.data == null)
        assertNull(dataSource.getCurrentUserId())
        assertNull(accounts.observeUserSession().first())
        assertNull(store.getSessionToken())
        assertNull(store.refreshToken())
    }

    @Test fun recoveryRequiresAnEmptySuccessAndNeverInstallsACredential() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(400))
        mockWebServer.enqueue(MockResponse().setResponseCode(204))
        assertTrue(accounts.completeRecovery("test@example.com", "123456", "password-new1") is RtiqaResult.Error)
        assertTrue(accounts.completeRecovery("test@example.com", "234567", "password-new1") is RtiqaResult.Success)
        repeat(2) {
            val req = mockWebServer.takeRequest()
            assertEquals("/api/v1/auth/recover/complete", req.path)
            assertNull(req.getHeader("Authorization"))
        }
        assertNull(store.getSessionToken())
        assertNull(store.refreshToken())
    }

    @Test fun `successful login persists REST token and active tenant`() = runBlocking {
        mockWebServer.enqueue(grant())
        val result = dataSource.login("test@example.com", "password")

        assertTrue(result is RtiqaResult.Success)
        val data = (result as RtiqaResult.Success).data
        assertEquals("user123", data.uid)
        assertEquals("test@example.com", data.email)
        assertEquals("Test User", data.displayName)

        assertEquals(token, store.getSessionToken())
        assertEquals("user123", dataSource.getCurrentUserId())
        assertEquals("rotate-me", store.refreshToken())
        assertEquals("user123", accounts.observeUserSession().first()?.id)
        assertEquals("org_456", store.getActiveOrganizationId())
    }

    @Test
    fun `invalid credentials map correctly to AuthError`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))

        val result = dataSource.login("test@example.com", "wrong")

        assertTrue(result is RtiqaResult.Error)
        val error = (result as RtiqaResult.Error).error
        assertTrue(error is RtiqaError.AuthError)
        assertEquals("credentials", error.message)
    }

    @Test
    fun `server error maps correctly to NetworkError`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(500).setBody("Server Error"))

        val result = dataSource.login("test@example.com", "password")

        assertTrue(result is RtiqaResult.Error)
        val error = (result as RtiqaResult.Error).error
        assertTrue(error is RtiqaError.NetworkError)
        assertEquals("unavailable", error.message)
    }

    @Test
    fun `logout clears REST session`() = runBlocking {
        mockWebServer.enqueue(grant())
        assertTrue(dataSource.login("test@example.com", "password") is RtiqaResult.Success)
        assertEquals("/api/v1/auth/login", mockWebServer.takeRequest().path)
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("{}"))


        val result = dataSource.logout()
        assertEquals("/api/v1/auth/logout", mockWebServer.takeRequest().path)
        assertTrue(result is RtiqaResult.Success)

        assertEquals(null, store.getSessionToken())
        assertEquals(null, store.getActiveOrganizationId())
    }

    @Test
    fun resetFailureIsNotReportedAsSuccess() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(503))
        assertTrue(dataSource.resetPassword("user@example.invalid") is RtiqaResult.Error)
        assertEquals("/api/v1/auth/reset-password", mockWebServer.takeRequest().path)
    }

    @Test fun localCleanupSurvivesRemoteLogoutFailure() = runBlocking {
        mockWebServer.enqueue(grant())
        assertTrue(dataSource.login("test@example.com", "password") is RtiqaResult.Success)
        mockWebServer.enqueue(MockResponse().setResponseCode(503))
        assertTrue(dataSource.logout() is RtiqaResult.Error)
        assertNull(dataSource.getCurrentUserId())
        assertNull(db.userProfileDao().getUserProfile().first())
        assertNull(store.refreshToken())
    }
}
