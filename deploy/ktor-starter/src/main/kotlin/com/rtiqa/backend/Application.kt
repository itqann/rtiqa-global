package com.rtiqa.backend

import com.rtiqa.backend.auth.SupabaseAuthClient
import com.rtiqa.backend.auth.authRoutes
import com.rtiqa.backend.auth.configureSecurity
import com.rtiqa.backend.courses.courseRoutes
import com.rtiqa.backend.gradebook.gradebookRoutes
import com.rtiqa.backend.config.DatabaseConfig
import com.rtiqa.backend.config.SupabaseConfig
import com.rtiqa.backend.database.DatabaseFactory
import com.rtiqa.backend.sync.userSyncRoutes
import com.rtiqa.backend.tournaments.tournamentRoutes
import com.rtiqa.backend.tournaments.logicCupRoutes
import com.rtiqa.backend.games.gameSyncRoutes
import com.rtiqa.backend.database.ReleaseSchema
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.http.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SystemHealth(
    val status: String,
    val database: String,
    val service: String,
    val timestamp: Long = System.currentTimeMillis()
)

fun main() {
    val dbConfig = DatabaseConfig.fromEnvironment()
    DatabaseFactory.init(dbConfig)

    val port = System.getenv("PORT")?.toIntOrNull() ?: System.getenv("KTOR_PORT")?.toIntOrNull() ?: 8081
    val server = embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module()
    }
    
    Runtime.getRuntime().addShutdownHook(Thread {
        DatabaseFactory.close()
        server.stop(1000, 2000)
    })
    
    server.start(wait = true)
}

fun Application.module() {
    val supabaseConfig = SupabaseConfig.fromEnvironment()
    val authClient = SupabaseAuthClient(supabaseConfig)
    
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            isLenient = false
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }
    

    val verifier = configureSecurity(supabaseConfig)
    val tutor = com.rtiqa.backend.tutor.schoolTutor()
    environment.monitor.subscribe(ApplicationStopped) { authClient.close() }
    
    val environmentName = System.getenv("KTOR_ENV") ?: "development"
    val authProvider = System.getenv("AUTH_PROVIDER_NAME") ?: "Supabase Auth"
    val dbProvider = System.getenv("DB_PROVIDER_NAME") ?: "PostgreSQL"

    routing {
        get("/live") { call.respondText("OK") }
        get("/health") {
            val dbHealthy = DatabaseFactory.checkHealth()
            val statusStr = if (dbHealthy) "UP" else "DEGRADED"
            val dbStr = if (dbHealthy) "UP" else "DOWN"
            val statusCode = if (dbHealthy) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
            
            call.respond(
                statusCode,
                SystemHealth(
                    status = statusStr,
                    database = dbStr,
                    service = "RTIQA Microservice Gateway Engine"
                )
            )
        }

        get("/api/v1/status") {
            call.respond(mapOf(
                "version" to "1.0.0",
                "environment" to environmentName,
                "auth_provider" to authProvider,
                "db_provider" to dbProvider,
                "schema_version" to ReleaseSchema.migrations.size.toString(),
                "game_sync" to ReleaseSchema.supportedGames.joinToString(",").ifEmpty { "DISABLED" },
                "global_curriculum" to if (ReleaseSchema.globalCurriculum) "ENABLED" else "DISABLED",
                "logic_cup" to if (ReleaseSchema.logicCup) "ENABLED" else "DISABLED"
            ))
        }
        
        authRoutes(authClient, DatabaseFactory::startSession,
            com.rtiqa.backend.auth.GoogleSignInService.configured(authClient)) {
            com.rtiqa.backend.auth.validateSessionGrant(verifier, it)
        }
        courseRoutes(com.rtiqa.backend.courses.CourseRepository(localized = true))
        gradebookRoutes()
        userSyncRoutes(tutor = tutor)
        gameSyncRoutes(available = ReleaseSchema.supportedGames.isNotEmpty(),
            supportedGameTypes = ReleaseSchema.supportedGames)
        if (ReleaseSchema.logicCup) {
            logicCupRoutes()
        } else {
            tournamentRoutes(com.rtiqa.backend.tournaments.TournamentRepository(localized = true))
        }
    }
}
