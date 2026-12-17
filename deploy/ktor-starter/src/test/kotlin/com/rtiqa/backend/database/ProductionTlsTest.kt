package com.rtiqa.backend.database

import com.zaxxer.hikari.HikariConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.postgresql.ssl.LibPQFactory
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class ProductionTlsTest {
    @Test
    fun productionUsesHostAndChainVerificationWithApprovedRoots() {
        val properties = HikariConfig().apply { configureProductionTls() }.dataSourceProperties
        assertEquals("verify-full", properties.getProperty("sslmode"))
        assertEquals("/app/certs/postgresql.crt", properties.getProperty("sslrootcert"))
        assertNull(properties.getProperty("sslfactory"))
        assertNull(properties.getProperty("sslhostnameverifier"))

        val roots = File("src/dist/certs/supabase-roots.crt")
        val certificates = roots.inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificates(it)
        }
        val expected = setOf(
            "807025ad50d4ed219d2c9c7d299c004f824eb00cf7f65afef607d07b72e6cafa",
            "5f9b77951a7aa1303f9b58eea9bfa89e358cfdc15f9786ff10d4930a722c9ae2"
        )
        assertEquals(expected.size, certificates.size)
        val fingerprints = certificates.map { cert ->
            cert as X509Certificate
            cert.checkValidity()
            cert.verify(cert.publicKey)
            assertTrue(cert.basicConstraints >= 0)
            assertTrue(cert.subjectX500Principal.name.contains("CN=Supabase Root 2021 CA"))
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
        }
        assertEquals(expected, fingerprints.toSet())
        properties.setProperty("sslrootcert", roots.absolutePath)
        assertTrue(LibPQFactory(properties).supportedCipherSuites.isNotEmpty())
    }
}
