package com.rtiqa.backend.config

import com.rtiqa.backend.database.DatabaseFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection

@Tag("postgres-integration")
class PoolIntegrationTest {
    @Test
    fun coldStartUsesRepeatableRead() {
        DatabaseFactory.init(DatabaseConfig(
            "jdbc:postgresql://127.0.0.1:5432/rtiqa_integration",
            "rtiqa_test", "rtiqa_test", maximumPoolSize = 1, minimumIdle = 0,
            connectionTimeoutMs = 4000
        ))
        try {
            checkNotNull(DatabaseFactory.getConnection()).use {
                assertEquals(Connection.TRANSACTION_REPEATABLE_READ, it.transactionIsolation)
            }
        } finally {
            DatabaseFactory.close()
        }
    }
}
