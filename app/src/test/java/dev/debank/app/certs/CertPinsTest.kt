package dev.debank.app.certs

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import org.junit.Test

/**
 * Pins the three Russian Trusted CA certificates bundled in res/raw.
 *
 * If one of these pins changes, the app's trust anchors changed — that must be a
 * deliberate, reviewed change (and the tech doc's expiry/rotation table updated).
 * Source: https://gu-st.ru/content/lending/russian_trusted_*_pem.crt (SHA-256 of DER).
 */
class CertPinsTest {

    private data class Cert(val file: String, val sha256: String, val notAfter: String)

    private val certs = listOf(
        Cert(
            "russian_trusted_root_ca.pem",
            "d26d2d0231b7c39f92cc738512ba54103519e4405d68b5bd703e9788ca8ecf31",
            "2032-02-27T21:04:15Z",
        ),
        Cert(
            "russian_trusted_sub_ca_2024.pem",
            "2155785036c900dbb5f1bb2a1569c80c55595bd6bf94867a29bbddbc7d88a3f2",
            "2029-07-19T12:50:41Z",
        ),
        Cert(
            "russian_trusted_sub_ca.pem",
            "bbbde2103e790b999ec62bd03cf625a5a2e7c316e10afe6a490eedead8b3fd9b",
            "2027-03-06T11:25:19Z",
        ),
    )

    private fun load(name: String): X509Certificate {
        val file = File("src/main/res/raw/$name")
        assertThat(file.isFile).isTrue()
        return file.inputStream().use { input ->
            CertificateFactory.getInstance("X.509").generateCertificate(input) as X509Certificate
        }
    }

    @Test
    fun `bundled CA certificates match pinned SHA-256 fingerprints`() {
        for (cert in certs) {
            val x509 = load(cert.file)
            val digest = MessageDigest.getInstance("SHA-256").digest(x509.encoded)
            val hex = digest.joinToString("") { "%02x".format(it) }
            assertThat(hex).isEqualTo(cert.sha256)
        }
    }

    @Test
    fun `bundled CA certificates are within their validity window`() {
        for (cert in certs) {
            val x509 = load(cert.file)
            assertThat(x509.notBefore.toInstant()).isLessThan(Instant.parse("2026-12-25T00:00:00Z"))
            assertThat(x509.notAfter.toInstant()).isEqualTo(Instant.parse(cert.notAfter))
        }
    }
}
