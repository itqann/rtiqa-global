package com.rtiqa.backend.database

import com.rtiqa.backend.auth.TenantContext
import com.rtiqa.backend.config.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.util.UUID
import com.rtiqa.backend.config.GlobalProject

data class SessionProfile(val organizationId: String?, val name: String, val streak: Int, val xp: Int, val coins: Int = 0)

internal fun HikariConfig.configureProductionTls() {
    // Keep the private roots with pgJDBC. Its default LibPQFactory validates the chain.
    addDataSourceProperty("sslmode", "verify-full")
    addDataSourceProperty("sslrootcert", "/app/certs/postgresql.crt")
}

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
            addDataSourceProperty("prepareThreshold", "0")
            addDataSourceProperty("connectTimeout", "5")
            addDataSourceProperty("socketTimeout", "15")
            if (GlobalProject.production) configureProductionTls()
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

    suspend fun <T> transactionWithTenant(context: TenantContext, block: suspend (Connection) -> T): T =
        scoped(context.userId, context.orgId, context.locale) { conn ->
            // Recheck in the same snapshot used by the protected query.
            check(membership(conn) == context.role.name) { "Membership changed" }
            block(conn)
        }

    private fun membership(conn: Connection): String? = conn.createStatement().use { stmt ->
        stmt.executeQuery("SELECT mobile.member_role()").use { rows ->
            if (rows.next()) rows.getString(1) else null
        }
    }

    suspend fun role(user: UUID, org: UUID): String? = scoped(user, org) { conn ->
        val role = membership(conn) ?: return@scoped null
        conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT mobile.allow_learning()").use {
                if (it.next() && it.getBoolean(1)) role else null
            }
        }
    }

    suspend fun checkAiEligibility(user: UUID, org: UUID? = null): String =
        checkAiEligibilityWithClearance(user, org).first

    /**
     * Checks active session, adult/guardian safeguarding clearance, optional tenant membership,
     * and daily learning usage quota inside a single repeatable-read snapshot.
     * Returns Pair(status, clearanceKind) where clearanceKind is "ADULT", "GUARDIAN", or null.
     */
    suspend fun checkAiEligibilityWithClearance(user: UUID, org: UUID? = null): Pair<String, String?> = scoped(user, org) { conn ->
        val (eligible, clearance) = conn.createStatement().use { stmt ->
            val roleCheck = if (org != null) "AND mobile.member_role() IS NOT NULL" else ""
            stmt.executeQuery(
                """SELECT mobile.live_session(mobile.actor())
                   AND mobile.clearance() IS NOT NULL
                   $roleCheck,
                   mobile.clearance()"""
            ).use { rows ->
                if (rows.next()) rows.getBoolean(1) to rows.getString(2) else false to null
            }
        }
        if (!eligible) return@scoped "NO_ACCESS" to null
        val withinUsage = conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT mobile.allow_learning()").use { rows ->
                rows.next() && rows.getBoolean(1)
            }
        }
        if (withinUsage) "ALLOWED" to clearance else "QUOTA_REACHED" to clearance
    }

    suspend fun <T> scoped(
        user: UUID?, org: UUID? = null, locale: String = "", block: suspend (Connection) -> T
    ): T = withContext(Dispatchers.IO) {
        checkNotNull(dataSource).connection.use { conn ->
            try {
                conn.prepareStatement(
                    """SELECT set_config('search_path','pg_catalog,mobile,pg_temp',true),
                       set_config('statement_timeout','7000',true), set_config('lock_timeout','2500',true),
                       set_config('app.current_user_id',?,true), set_config('app.current_tenant_id',?,true),
                       set_config('app.locale',?,true)"""
                ).use { stmt ->
                    stmt.setString(1, user?.toString().orEmpty())
                    stmt.setString(2, org?.toString().orEmpty())
                    stmt.setString(3, locale)
                    stmt.execute()
                }
                val result = block(conn)
                conn.commit()
                result
            } catch (error: Throwable) {
                runCatching { conn.rollback() }
                throw error
            }
        }
    }

    suspend fun checkHealth(): Boolean = try {
        scoped(null) { conn -> ReleaseSchema.ready(conn) }
    } catch (e: Exception) {
        logger.error("Database readiness failure: ${e.javaClass.simpleName}")
        false
    }

    fun close() = dataSource?.close()

    // Only called with the user returned by a successful Supabase grant.
    suspend fun startSession(id: String, email: String, name: String): SessionProfile =
        scoped(UUID.fromString(id)) { conn ->
            conn.prepareStatement(
                """INSERT INTO profiles(id,email,name) VALUES (actor(),?,?)
                   ON CONFLICT(id) DO UPDATE SET email=excluded.email
                   WHERE profiles.email IS DISTINCT FROM excluded.email"""
            ).use {
                it.setString(1, email)
                it.setString(2, name.trim().take(255))
                it.executeUpdate()
            }
            conn.createStatement().use { stmt ->
                stmt.executeUpdate("INSERT INTO user_child_safety(user_id) VALUES (actor()) ON CONFLICT DO NOTHING")
                val organization = stmt.executeQuery(
                    """SELECT m.organization_id FROM organization_members m
                       JOIN organizations o ON o.id=m.organization_id WHERE m.user_id=actor()
                       AND m.status='ACTIVE' AND o.status='ACTIVE'
                       ORDER BY m.created_at, m.organization_id LIMIT 1"""
                ).use { if (it.next()) it.getString(1) else null }
                stmt.executeQuery("SELECT name,streak_days,level_xp,${ReleaseSchema.profileCoins} FROM profiles WHERE id=actor()").use {
                    check(it.next())
                    SessionProfile(organization, it.getString(1), it.getInt(2), it.getInt(3), it.getInt(4))
                }
            }
        }
}
