package com.rtiqa.backend.config

import java.net.URI

object GlobalProject {
    const val REF = "utihaatmnfqtlugrhpkj"
    val production = System.getenv("K_SERVICE") != null || System.getenv("KTOR_ENV") == "production"

    fun validateAuth(origin: String, key: String) {
        require(origin == "https://$REF.supabase.co" && key.startsWith("sb_publishable_")) {
            "Expected the Global Android Auth origin and a publishable key"
        }
    }

    fun validateDatabase(url: String, user: String) {
        // JDBC parameters can override driver security properties. Supply them in code only.
        val uri = runCatching { URI(url.removePrefix("jdbc:")) }.getOrNull()
        require(uri != null && uri.scheme == "postgresql" && uri.path == "/postgres" &&
            uri.rawQuery == null && uri.rawFragment == null && uri.rawUserInfo == null &&
            ((uri.host == "db.$REF.supabase.co" && uri.port == 5432 && user == "rtiqa_runtime") ||
                (Regex("aws-[0-9]+-ap-south-1[.]pooler[.]supabase[.]com").matches(uri.host.orEmpty()) &&
                    uri.port in setOf(5432,6543) && user == "rtiqa_runtime.$REF"))) {
            "Expected Global Android direct or regional pooler endpoint and restricted runtime identity"
        }
    }
}
