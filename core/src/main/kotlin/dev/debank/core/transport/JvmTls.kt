package dev.debank.core.transport

import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * OkHttp TLS setup for the bank's hosts: the platform CA bundle plus the three
 * bundled Russian Trusted CA PEMs. Trust anchors are loaded once from static
 * resources; certificates presented during a handshake are never added.
 */
object JvmTls {
    private val CERT_RESOURCES = listOf(
        "certs/russian_trusted_root_ca.pem",
        "certs/russian_trusted_sub_ca_2024.pem",
        "certs/russian_trusted_sub_ca.pem",
    )

    fun trustManager(): X509TrustManager =
        CompositeTrustManager(systemTrustManager(), russianTrustManager())

    fun buildClient(): OkHttpClient {
        val trustManager = trustManager()
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), null)
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun systemTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("no system X509TrustManager available")
    }

    private fun russianTrustManager(): X509TrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null, null)
        val factory = CertificateFactory.getInstance("X.509")
        var index = 0
        for (resource in CERT_RESOURCES) {
            val stream = openResource(resource)
                ?: throw IllegalStateException("missing certificate resource: $resource")
            stream.use { input ->
                val certs = factory.generateCertificates(input).filterIsInstance<X509Certificate>()
                if (certs.isEmpty()) {
                    throw IllegalStateException("no X.509 certificate in $resource")
                }
                for (cert in certs) {
                    store.setCertificateEntry("ru-${index++}", cert)
                }
            }
        }
        val trustFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustFactory.init(store)
        return trustFactory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("no Russian Trusted X509TrustManager available")
    }

    private fun openResource(path: String): InputStream? =
        Thread.currentThread().contextClassLoader?.getResourceAsStream(path)
            ?: JvmTls::class.java.classLoader?.getResourceAsStream(path)
            ?: ClassLoader.getSystemResourceAsStream(path)
}

private class CompositeTrustManager(
    private val system: X509TrustManager,
    private val russian: X509TrustManager,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        try {
            system.checkClientTrusted(chain, authType)
        } catch (first: CertificateException) {
            try {
                russian.checkClientTrusted(chain, authType)
            } catch (second: CertificateException) {
                second.addSuppressed(first)
                throw second
            }
        }
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        try {
            system.checkServerTrusted(chain, authType)
        } catch (first: CertificateException) {
            try {
                russian.checkServerTrusted(chain, authType)
            } catch (second: CertificateException) {
                second.addSuppressed(first)
                throw second
            }
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> =
        system.acceptedIssuers + russian.acceptedIssuers
}
