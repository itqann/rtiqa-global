package com.rtiqa.core.network

import com.rtiqa.core.network.session.currentAccessToken
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class AccessTokenTest {
    private fun token(exp: Long) = "header." + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"exp":$exp}""".toByteArray()) + ".signature"

    @Test fun expiredOrMalformedSessionsFailClosed() {
        assertFalse(currentAccessToken(token(100),100))
        assertFalse(currentAccessToken(token(999999),100))
        assertFalse(currentAccessToken("opaque",100))
        assertFalse(currentAccessToken("h.e30.s",100))
    }
    @Test fun currentSessionCanBePresentedForServerVerification() {
        assertTrue(currentAccessToken(token(101),100))
    }
}
