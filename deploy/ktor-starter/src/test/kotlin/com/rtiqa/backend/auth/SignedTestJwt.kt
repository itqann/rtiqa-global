package com.rtiqa.backend.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.server.auth.AuthenticationConfig
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import java.util.Date
import java.util.UUID

private val testAlgorithm = Algorithm.HMAC256("rtiqa-test-only-not-a-production-secret")

internal fun AuthenticationConfig.signedTestJwt() {
    jwt("auth-jwt") {
        verifier(JWT.require(testAlgorithm).withIssuer("rtiqa-test").build())
        validate { credential -> JWTPrincipal(credential.payload) }
    }
}

internal fun testBearer(userId: UUID): String = "Bearer " + JWT.create()
    .withIssuer("rtiqa-test")
    .withSubject(userId.toString())
    .withExpiresAt(Date(System.currentTimeMillis() + 60_000))
    .sign(testAlgorithm)
