package com.rtiqa.backend.auth

import com.rtiqa.backend.config.SupabaseConfig
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecoveryTransportTest {
    @Test fun recoveryUsesOnlyVerifiedGrantAndRevokesSessions() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext("/auth/v1/") { ex ->
            val path = ex.requestURI.path.substringAfterLast('/')
            calls.add(ex.requestMethod + " " + path)
            val body = ex.requestBody.bufferedReader().readText()
            val authorized = ex.requestHeaders.getFirst("Authorization") == "Bearer verified"
            val status = when {
                ex.requestHeaders.getFirst("apikey") != "public-test" -> 403
                path == "verify" && "recovery" in body && "12345678" in body && "new-password" !in body -> 200
                path == "user" && authorized && "new-password" in body -> 200
                path == "logout" && authorized -> 204
                else -> 400
            }
            val payload = if (path == "verify" && status == 200)
                """{"access_token":"verified","token_type":"bearer","expires_in":60,"refresh_token":"unused","user":{"id":"subject"}}"""
            else "{}"
            ex.responseHeaders.set("Content-Type","application/json")
            ex.sendResponseHeaders(status,if (status == 204) -1 else payload.length.toLong())
            if (status != 204) ex.responseBody.write(payload.toByteArray())
            ex.close()
        }
        server.start()
        try {
            val client = SupabaseAuthClient(SupabaseConfig("http://127.0.0.1:${server.address.port}","public-test"))
            val request = Recovery("person@example.invalid","12345678","new-password")
            assertFalse(client.completeRecovery(request.copy(code="00000000")))
            assertEquals(listOf("POST verify"),calls)
            assertTrue(client.completeRecovery(request))
            assertEquals(listOf("POST verify","POST verify","PUT user","POST logout"),calls)
        } finally {
            server.stop(0)
        }
    }
}
