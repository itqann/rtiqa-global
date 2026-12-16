package com.rtiqa.core.network

import com.rtiqa.core.network.api.LoginRequestDto
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt in with RTIQA_TEST_KTOR=1 against a local container mapped to 127.0.0.1:19090. */
class KtorContainerTest {
    @Test
    fun androidContractReachesKtor() {
        assumeTrue(System.getenv("RTIQA_TEST_KTOR") == "1")
        val api = RetrofitNetworkClient.createApiService(
            OkHttpClient(), baseUrl = "http://127.0.0.1:19090/"
        )
        runBlocking {
            assertEquals(400, api.login(LoginRequestDto("", "")).code())
            assertEquals(401, api.getCourses().code())
        }
    }
}
