pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

// CI and release jobs provide JDK 17. No toolchain download plugin is required.

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Rtiqa"

include(":app")
include(":core")
include(":core-ui")
include(":core-design")
include(":core-domain")
include(":core-data")
include(":core-network")
include(":core-database")
include(":core-ai")
include(":feature-auth")
include(":feature-home")
include(":feature-courses")
include(":feature-lessons")
include(":feature-quiz")
include(":feature-ai")
include(":feature-offline")
include(":feature-profile")
include(":feature-settings")
include(":feature-admin")
