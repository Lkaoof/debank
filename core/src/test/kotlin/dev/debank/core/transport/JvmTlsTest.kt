package dev.debank.core.transport

import com.google.common.truth.Truth.assertThat
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import org.junit.Assert.assertThrows
import org.junit.Test

class JvmTlsTest {
    private data class Pin(val file: String, val sha256: String, val notAfter: String)

    private val pins = listOf(
        Pin(
            "russian_trusted_root_ca.pem",
            "d26d2d0231b7c39f92cc738512ba54103519e4405d68b5bd703e9788ca8ecf31",
            "2032-02-27T21:04:15Z",
        ),
        Pin(
            "russian_trusted_sub_ca_2024.pem",
            "2155785036c900dbb5f1bb2a1569c80c55595bd6bf94867a29bbddbc7d88a3f2",
            "2029-07-19T12:50:41Z",
        ),
        Pin(
            "russian_trusted_sub_ca.pem",
            "bbbde2103e790b999ec62bd03cf625a5a2e7c316e10afe6a490eedead8b3fd9b",
            "2027-03-06T11:25:19Z",
        ),
    )

    private fun load(file: String): X509Certificate {
        val stream = javaClass.classLoader.getResourceAsStream("certs/$file")
        assertThat(stream).isNotNull()
        return stream!!.use { input ->
            CertificateFactory.getInstance("X.509").generateCertificate(input) as X509Certificate
        }
    }

    @Test
    fun `bundled certificates match pinned SHA-256 fingerprints and validity`() {
        for (pin in pins) {
            val cert = load(pin.file)
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            val hex = digest.joinToString("") { "%02x".format(it) }
            assertThat(hex).isEqualTo(pin.sha256)
            assertThat(cert.notBefore.toInstant()).isLessThan(Instant.parse("2026-12-25T00:00:00Z"))
            assertThat(cert.notAfter.toInstant()).isEqualTo(Instant.parse(pin.notAfter))
        }
    }

    @Test
    fun `trust manager combines system and Russian anchors`() {
        val manager = JvmTls.trustManager()
        val accepted = manager.acceptedIssuers.map { it.encoded.toList() }.toSet()
        for (pin in pins) {
            assertThat(accepted).contains(load(pin.file).encoded.toList())
        }
        assertThat(manager.acceptedIssuers.size).isGreaterThan(3)
    }

    @Test
    fun `trust manager rejects an unknown or empty chain`() {
        val manager = JvmTls.trustManager()
        assertThrows(Exception::class.java) {
            manager.checkServerTrusted(emptyArray(), "RSA")
        }
    }

    @Test
    fun `client disables redirects and uses the configured timeouts`() {
        val client = JvmTls.buildClient()
        assertThat(client.followRedirects).isFalse()
        assertThat(client.followSslRedirects).isFalse()
        assertThat(client.connectTimeoutMillis).isEqualTo(10_000)
        assertThat(client.readTimeoutMillis).isEqualTo(25_000)
        assertThat(client.callTimeoutMillis).isEqualTo(30_000)
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
