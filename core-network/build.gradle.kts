import java.net.URI

plugins {
    alias(libs.plugins.android.library)
}

// One reviewed Cloud Run service for every client, including the isolated phone build.
val apiOrigin = providers.fileContents(layout.projectDirectory.file("api-origin.txt")).asText.get().trim()
val endpoint = URI(apiOrigin)
require(endpoint.scheme == "https" && endpoint.host != null && apiOrigin == "https://${endpoint.host}" &&
    endpoint.host == "rtiqa-ktor-api-34871623051.asia-south1.run.app") {
    "Expected the verified Global Android service origin"
}
listOf(providers.gradleProperty("RTIQA_API_ORIGIN"), providers.environmentVariable("RTIQA_API_ORIGIN"))
    .forEach { configured ->
        require(configured.orNull?.removeSuffix("/")?.let { it == apiOrigin } ?: true) {
            "RTIQA_API_ORIGIN conflicts with the verified Cloud Run service"
        }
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
