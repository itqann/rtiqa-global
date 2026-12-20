plugins {
    id("org.jetbrains.kotlin.jvm") version "2.0.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.0"
    application
}

group = "com.rtiqa.backend"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation("io.ktor:ktor-server-core-jvm:2.3.8")
    implementation("io.ktor:ktor-server-netty-jvm:2.3.8")
    implementation("io.ktor:ktor-server-auth-jvm:2.3.8")
    implementation("io.ktor:ktor-server-auth-jwt-jvm:2.3.8")
    implementation("com.auth0:jwks-rsa:0.22.1")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:2.3.8")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:2.3.8")
    implementation("io.ktor:ktor-server-cors-jvm:2.3.8")
    implementation("io.ktor:ktor-client-core-jvm:2.3.8")
    implementation("io.ktor:ktor-client-cio-jvm:2.3.8")
    implementation("io.ktor:ktor-client-content-negotiation-jvm:2.3.8")
    implementation("io.ktor:ktor-server-websockets-jvm:2.3.8")
    implementation("io.ktor:ktor-server-metrics-micrometer-jvm:2.3.8")
    implementation("org.postgresql:postgresql:42.7.2")
    implementation("com.zaxxer:HikariCP:5.1.0")
    implementation("ch.qos.logback:logback-classic:1.4.14")

    testImplementation("io.ktor:ktor-server-test-host-jvm:2.3.8")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testImplementation("com.h2database:h2:2.2.224")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

sourceSets {
    getByName("main") {
        kotlin.srcDirs("src/main/kotlin")
    }
    getByName("test") {
        kotlin.srcDirs("src/test/kotlin")
    }
}

// Package only the approved schema. Adding a candidate SQL file cannot change a release.
val releaseFiles = providers.fileContents(layout.projectDirectory.file("src/main/resources/db/release.txt"))
    .asText.get().trim().lines()
check(releaseFiles.size in 14..19 && releaseFiles.withIndex().all { (index, name) ->
    name.matches(Regex("V${index + 1}__[a-z0-9_]+[.]sql")) &&
        file("src/main/resources/db/migration/$name").isFile
}) { "Invalid database release manifest" }

tasks.processResources {
    val approved = releaseFiles.toSet()
    inputs.property("releaseFiles", approved)
    filesMatching("db/migration/*.sql") {
        if (name !in approved) exclude()
    }
}

tasks.test {
    useJUnitPlatform { excludeTags("postgres-integration") }
}

// Deliberately separate: regular JVM tests need no external database.
// CI always runs this additional suite against an isolated PostgreSQL service.
tasks.register<Test>("postgresIntegrationTest") {
    description = "Apply real migrations and test tournaments on disposable PostgreSQL"
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform { includeTags("postgres-integration") }
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showCauses = true
    }
    shouldRunAfter(tasks.test)
    // A real database must be checked on every invocation, even if sources are unchanged.
    outputs.upToDateWhen { false }
}

application {
    mainClass.set("com.rtiqa.backend.ApplicationKt")
}
