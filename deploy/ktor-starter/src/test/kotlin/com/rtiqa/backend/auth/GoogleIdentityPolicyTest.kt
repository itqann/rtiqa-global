package com.rtiqa.backend.auth

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

class GoogleIdentityPolicyTest {
    @TestFactory
    fun googleIdentitySecurity(): List<DynamicTest> = GoogleIdentityPolicyCases.cases.map { (name, test) ->
        DynamicTest.dynamicTest(name) { test() }
    }
}
