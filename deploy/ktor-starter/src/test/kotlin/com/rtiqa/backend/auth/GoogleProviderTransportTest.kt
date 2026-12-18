package com.rtiqa.backend.auth

import com.rtiqa.backend.config.SupabaseConfig
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Exercises the actual CIO HTTP transport against an isolated Auth contract endpoint.
 * Real Google credentials and a hosted Supabase account are not required for CI.
 */
class GoogleProviderTransportTest {
    @Test fun providerSettingsAndIdTokenExchangeFollowTheSupabaseContract() = runBlocking {
        data class Exchange(val method: String, val query: String?, val key: String?,
            val authorization: String?, val body: String)
        val token = "synthetic-google-token"
        val nonce = "ab".repeat(32)
        val seen = AtomicReference<Exchange>()
        val settings = AtomicReference("""{"external":{"google":true,"email":true}}""")
        val status = AtomicReference(200)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/auth/v1/settings") { request ->
            val bytes = settings.get().toByteArray()
            request.responseHeaders.add("Content-Type","application/json")
            request.sendResponseHeaders(200, bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.createContext("/auth/v1/token") { request ->
            seen.set(Exchange(request.requestMethod, request.requestURI.rawQuery,
                request.requestHeaders.getFirst("apikey"),request.requestHeaders.getFirst("Authorization"),
                request.requestBody.bufferedReader().use { it.readText() }))
            val code = status.get()
            val body = if(code == 200) """{"access_token":"synthetic-access","token_type":"bearer",
              "expires_in":3600,"refresh_token":"synthetic-refresh",
              "user":{"id":"user","email":"learner@gmail.com","email_confirmed_at":"2026-01-01T00:00:00Z"}}"""
                else """{"error_code":"invalid_credentials","msg":"private upstream details"}"""
            val bytes = body.toByteArray()
            request.responseHeaders.add("Content-Type","application/json")
            request.sendResponseHeaders(code,bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.start()
        val auth = SupabaseAuthClient(SupabaseConfig("http://127.0.0.1:${server.address.port}","test-key"))
        try {
            assertTrue(auth.googleProviderEnabled())
            settings.set("""{"external":{"google":false}}""")
            assertFalse(auth.googleProviderEnabled())
            settings.set("""{"external":{"google":"true"}}""")
            assertFalse(auth.googleProviderEnabled())
            settings.set("""{"external":{}}""")
            assertFalse(auth.googleProviderEnabled())
            val grant = auth.loginWithGoogle(token,nonce).getOrThrow()
            assertEquals("synthetic-refresh",grant.refresh_token)
            assertTrue(grant.confirmedFor("learner@gmail.com"))
            val request = checkNotNull(seen.get())
            assertEquals("POST",request.method)
            assertEquals("grant_type=id_token",request.query)
            assertEquals("test-key",request.key)
            assertNull(request.authorization)
            val body = Json.parseToJsonElement(request.body).jsonObject
            assertEquals(setOf("provider","id_token","nonce"),body.keys)
            assertEquals("google",body.getValue("provider").jsonPrimitive.content)
            assertEquals(token,body.getValue("id_token").jsonPrimitive.content)
            assertEquals(nonce,body.getValue("nonce").jsonPrimitive.content)
            status.set(400)
            val failure = auth.loginWithGoogle(token,nonce).exceptionOrNull()
            assertTrue(failure is AuthFailure)
            assertEquals(AuthIssue.INVALID,(failure as AuthFailure).issue)
            assertFalse(failure.message.orEmpty().contains("private upstream details"))
        } finally { auth.close(); server.stop(0) }
    }
}
