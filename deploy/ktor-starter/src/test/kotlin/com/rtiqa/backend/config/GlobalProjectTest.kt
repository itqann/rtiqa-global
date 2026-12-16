package com.rtiqa.backend.config

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class GlobalProjectTest {
    @Test fun allowOnlyIndependentAuth() {
        GlobalProject.validateAuth("https://${GlobalProject.REF}.supabase.co", "sb_publishable_local")
        assertThrows(IllegalArgumentException::class.java) {
            GlobalProject.validateAuth("https://other.supabase.co", "sb_publishable_local")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GlobalProject.validateAuth("https://${GlobalProject.REF}.supabase.co", "sb_secret_local")
        }
    }
    @Test fun poolerProjectAndRoleMustMatch() {
        val url = "jdbc:postgresql://aws-0-ap-south-1.pooler.supabase.com:6543/postgres"
        val user = "rtiqa_runtime.${GlobalProject.REF}"
        GlobalProject.validateDatabase(url, user)
        for (invalid in listOf("postgres", "rtiqa_runtime.other", "postgres.${GlobalProject.REF}")) {
            assertThrows(IllegalArgumentException::class.java) { GlobalProject.validateDatabase(url, invalid) }
        }
        for (invalid in listOf("$url?sslmode=disable", "$url?currentSchema=public", url.replace("ap-south-1","us-east-1"))) {
            assertThrows(IllegalArgumentException::class.java) { GlobalProject.validateDatabase(invalid,user) }
        }
    }
}
