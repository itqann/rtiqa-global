# 💻 RTIQA Development & Setup Guide

This guide provides instructions for setting up your local environment, building the application, running tests, and managing dependencies.

---

## 📋 Prerequisites

- **JDK**: Version 17 (Temurin recommended)
- **Android Studio**: Ladybug (2024.2.1) or newer
- **Android SDK**: API Level 35 (Compile), API Level 26+ (Minimum)
- **Gradle**: 8.7+ (Kotlin DSL `.gradle.kts`)

---

## 🚀 Building the App

### Command Line
To build the debug APK from the root directory:
```bash
./gradlew assembleDebug
```

To run a clean build (only if necessary):
```bash
./gradlew clean assembleDebug
```

---

## 🧪 Running Unit & Integration Tests

RTIQA uses fast JVM-based local testing for ViewModels, Repositories, DAOs, and Mappers.

### Run All Unit Tests
```bash
./gradlew testDebugUnitTest
```

### Run Tests for a Specific Module
```bash
./gradlew :app:testDebugUnitTest
./gradlew :core-data:testDebugUnitTest
```

---

## 🔑 Environment Variables & API Keys

Use an installed JDK 17 and the checked-in Gradle wrapper. The build does not provision Java toolchains.
The Android client uses the reviewed HTTPS origin in `core-network/api-origin.txt`.
Gradle rejects conflicting `RTIQA_API_ORIGIN` settings. Keep provider credentials on the server.
Run `python3 -IB deploy/ktor-starter/ops/check_api.py` for a read-only service check.
The Android connected APK workflow installs a separately identified, non-debuggable staging build on API 35.
Its instrumentation test checks database readiness and the anonymous 401 via the Android client.
Download the seven-day artifact and compare the APK SHA-256 with the artifact name. Extract the ZIP
and install `app-staging.apk`. A new CI signing key may require removing an older staging install,
which clears local staging data. Keep Play signing material out of this workflow.
Android does not consume the backend .env file. Local guidance remains available without provider access.

---

## 📁 Repository Structure

```
├── app/                  # Application container & main entry
├── core-ai/              # AI abstractions & Gemini interfaces
├── core-data/            # Repositories & offline sync manager
├── core-database/        # Room Database, DAOs & Entities
├── core-design/          # Design tokens & core styling
├── core-domain/          # Shared domain models & result states
├── core-network/         # Retrofit, Ktor & HTTP clients
├── core-ui/              # Shared Compose UI design system
├── feature-admin/        # Administrative & school dashboard
├── feature-ai/           # Interactive AI Tutor UI
├── feature-auth/         # Authentication & login flow
├── feature-courses/      # Course management & catalog UI
├── feature-home/         # Student dashboard & hero UI
├── feature-lessons/      # Lesson player & content viewer
├── feature-offline/      # Offline downloads & sync manager
├── feature-profile/      # User profile, badges & certificates
├── feature-quiz/         # Interactive quizzes & assessments
├── feature-settings/     # App settings & preferences
├── docs/                 # Architectural & development docs
└── gradle/               # Gradle wrapper & version catalog
```

---

## 💡 Code Formatting & Verification

Before submitting code:
1. Ensure code adheres to `.editorconfig` rules.
2. Verify all tests pass cleanly:
   ```bash
   gradle testDebugUnitTest
   ```
3. Ensure APK compiles without errors:
   ```bash
   gradle assembleDebug
   ```
