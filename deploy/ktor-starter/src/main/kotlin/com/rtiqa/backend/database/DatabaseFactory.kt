package com.rtiqa.backend.database

import com.rtiqa.backend.auth.TenantContext
import com.rtiqa.backend.config.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.Connection

object DatabaseFactory {
    private val logger = LoggerFactory.getLogger(DatabaseFactory::class.java)
    private var dataSource: HikariDataSource? = null

    fun init(config: DatabaseConfig = DatabaseConfig.fromEnvironment()) {
        if (config.jdbcUrl.isBlank()) {
            throw IllegalStateException("Configuration error: DATABASE_URL environment variable is required and cannot be blank.")
        }
        if (config.username.isBlank()) {
            throw IllegalStateException("Configuration error: DATABASE_USER environment variable is required and cannot be blank.")
        }
        if (config.password.isBlank()) {
            throw IllegalStateException("Configuration error: DATABASE_PASSWORD environment variable is required and cannot be blank.")
        }

        val hikariConfig = HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            username = config.username
            password = config.password
            driverClassName = "org.postgresql.Driver"
            maximumPoolSize = config.maximumPoolSize
            minimumIdle = config.minimumIdle
            connectionTimeout = config.connectionTimeoutMs
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_REPEATABLE_READ"
            // Use JDBC4 isValid. A validation query opens a transaction before Hikari sets isolation.
            if (System.getenv("KTOR_ENV") == "production") {
                addDataSourceProperty("sslmode", "require")
            }
            // Let Netty bind PORT while the startup probe waits for PostgreSQL.
            initializationFailTimeout = -1
            validate()
        }

        try {
            dataSource = HikariDataSource(hikariConfig)
            logger.info("HikariCP PostgreSQL connection pool initialized successfully")
        } catch (e: Exception) {
            logger.error("Failed to initialize HikariCP connection pool: ${e.javaClass.simpleName}")
            throw e
        }
    }

    fun getConnection(): Connection? {
        return try {
            dataSource?.connection
        } catch (e: Exception) {
            logger.error("Failed to acquire database connection: ${e.javaClass.simpleName}")
            null
        }
    }

    suspend fun <T> transactionWithTenant(context: TenantContext, block: suspend (Connection) -> T): T = withContext(Dispatchers.IO) {
        val ds = dataSource ?: throw IllegalStateException("Database not initialized")
        val conn = ds.connection
        val originalAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            conn.prepareStatement("SELECT set_config('app.current_tenant_id', ?, true)").use { stmt ->
                stmt.setString(1, context.orgId.toString())
                stmt.executeQuery().use { it.next() }
            }
            conn.prepareStatement("SELECT set_config('app.current_user_id', ?, true)").use { stmt ->
                stmt.setString(1, context.userId.toString())
                stmt.executeQuery().use { it.next() }
            }
            
            val result = block(conn)
            conn.commit()
            result
        } catch (e: Exception) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = originalAutoCommit
            conn.close()
        }
    }

    suspend fun <T> transaction(block: suspend (Connection) -> T): T = withContext(Dispatchers.IO) {
        val ds = dataSource ?: throw IllegalStateException("Database not initialized")
        val conn = ds.connection
        val originalAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            val result = block(conn)
            conn.commit()
            result
        } catch (e: Exception) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = originalAutoCommit
            conn.close()
        }
    }

    fun checkHealth(): Boolean {
        val ds = dataSource ?: return false
        return try {
            ds.connection.use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery(
                        """SELECT 1 FROM profiles, organization_members, organizations,
                           courses, tournaments, skills_mastery WHERE FALSE"""
                    ).close()
                    stmt.executeQuery("SELECT 1").use { rs ->
                        rs.next()
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("Database health check query failed: ${e.javaClass.simpleName}")
            false
        }
    }

    fun close() {
        try {
            dataSource?.close()
            logger.info("HikariCP connection pool closed gracefully.")
        } catch (e: Exception) {
            logger.error("Error closing connection pool: ${e.javaClass.simpleName}")
        }
    }

    suspend fun activeOrganization(userId: String): String? = transaction { connection ->
        connection.prepareStatement(
            """SELECT m.organization_id FROM organization_members m
               JOIN organizations o ON o.id = m.organization_id
               WHERE m.user_id = ? AND m.status = 'ACTIVE' AND o.status = 'ACTIVE'
               ORDER BY m.created_at, m.organization_id LIMIT 1"""
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(userId))
            statement.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }
}
