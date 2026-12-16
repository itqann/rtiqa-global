import java.net.URI

plugins {
    alias(libs.plugins.android.library)
}

// Never send credentials to an unverified platform domain.
val apiOrigin = providers.gradleProperty("RTIQA_API_ORIGIN")
    .orElse(providers.environmentVariable("RTIQA_API_ORIGIN"))
    .orNull?.removeSuffix("/") ?: "https://unconfigured.invalid"
require(Regex("https://[a-zA-Z0-9.-]+").matches(apiOrigin) && URI(apiOrigin).host != null) {
    "RTIQA_API_ORIGIN must be an HTTPS origin without credentials, paths or query parameters"
}
android {
    buildFeatures { buildConfig = true }
    namespace = "com.rtiqa.core.network"
    compileSdk = 36
    defaultConfig {
        minSdk = 24
        buildConfigField("String", "API_URL", "\"$apiOrigin/\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":core-domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.retrofit)
    implementation(libs.converter.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.okhttp)
    implementation(libs.logging.interceptor)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

// A missing deployment URL must never produce a distributable release.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    val configured = apiOrigin != "https://unconfigured.invalid"
    doFirst { check(configured) { "Set RTIQA_API_ORIGIN to the verified Ktor HTTPS origin" } }
}
