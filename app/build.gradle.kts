

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  
}

android {
  namespace = "com.rtiqa.mobile"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.rtiqa.edu"
    minSdk = 24
    targetSdk = 36
    versionCode = System.getenv("RTIQA_VERSION_CODE")?.toInt()?.also { require(it > 0) } ?: 1
    versionName = System.getenv("RTIQA_VERSION_NAME")?.removePrefix("v") ?: "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    getByName("debug") {
      // Preserve existing local debug installations; clean CI uses AGP's default key.
      val localDebugKeystore = rootProject.file("debug.keystore")
      if (localDebugKeystore.isFile) {
        storeFile = localDebugKeystore
      }
    }
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    create("staging") {
      initWith(getByName("debug"))
      applicationIdSuffix = ".staging"
      versionNameSuffix = "-staging"
      matchingFallbacks.add("debug")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.addAll(
    listOf(
      "GEMINI_API_KEY",
      "AUTH_PROVIDER_NAME",
      "DB_PROVIDER_NAME",
      "DIRECTUS_ADMIN_EMAIL",
      "DIRECTUS_ADMIN_PASSWORD",
      "DIRECTUS_KEY",
      "DIRECTUS_PORT",
      "DIRECTUS_SECRET",
      "KEYCLOAK_ADMIN",
      "KEYCLOAK_ADMIN_PASSWORD",
      "KEYCLOAK_PORT",
      "KTOR_ENV",
      "KTOR_PORT",
      "LIVEKIT_API_KEY",
      "LIVEKIT_API_SECRET",
      "LIVEKIT_HTTP_PORT",
      "MEDIA_PROVIDER_NAME",
      "POSTGRES_DB",
      "POSTGRES_PASSWORD",
      "POSTGRES_PORT",
      "POSTGRES_USER",
      "QDRANT_API_KEY",
      "QDRANT_GRPC_PORT",
      "QDRANT_REST_PORT",
      "SEARCH_PROVIDER_NAME",
      "TYPESENSE_API_KEY",
      "TYPESENSE_PORT",
      "VECTOR_PROVIDER_NAME",
    )
  )
}



// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(project(":core"))
  implementation(project(":core-design"))
  implementation(project(":core-ui"))
  implementation(project(":core-domain"))
  implementation(project(":core-data"))
  implementation(project(":core-network"))
  implementation(project(":core-database"))
  implementation(project(":core-ai"))
  implementation(project(":feature-auth"))
  implementation(project(":feature-home"))
  implementation(project(":feature-courses"))
  implementation(project(":feature-lessons"))
  implementation(project(":feature-quiz"))
  implementation(project(":feature-ai"))
  implementation(project(":feature-offline"))
  implementation(project(":feature-profile"))
  implementation(project(":feature-settings"))
  implementation(project(":feature-admin"))

  implementation(platform(libs.androidx.compose.bom))
  
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  
  
  
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
