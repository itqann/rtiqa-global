package com.rtiqa.backend.auth

import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class Recovery(val email: String, val code: String, val password: String) {
    fun valid() = email.length in 3..254 && '@' in email && code.matches(Regex("[0-9]{6,10}")) &&
        password.length in 12..128 && password.isNotBlank()
    override fun toString() = "Recovery(redacted)"
}

// Additional per-instance limit. The provider must enforce cross-instance OTP limits too.
internal class AuthBudget(private val clock: () -> Long = System::nanoTime) {
    private val counts = mutableMapOf<List<Byte>, Int>()
    private var start = clock()
    private var attempts = 0

    @Synchronized
    fun accept(operation: String, email: String): Boolean {
        val now = clock()
        if (now - start >= 60_000_000_000L) {
            counts.clear()
            attempts = 0
            start = now
        }
        if (attempts >= 300 || email.length > 254) return false
        attempts++
        val key = MessageDigest.getInstance("SHA-256")
            .digest("$operation/${email.trim().lowercase()}".toByteArray()).toList()
        val n = (counts[key] ?: 0) + 1
        counts[key] = n
        return n <= if (operation == "recover") 2 else 5
    }
}
