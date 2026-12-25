package dev.debank.core.transport

import dev.debank.core.errors.TransportException
import dev.debank.core.protocol.HttpRequest
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class OkHttpEngine(
    private val client: OkHttpClient = JvmTls.buildClient(),
    private val rateLimiter: RateLimiter? = null,
) : HttpEngine {
    override suspend fun send(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val host = hostOf(request.url)
        if (rateLimiter != null && host != null) {
            rateLimiter.acquire(host)
        }
        val builder = Request.Builder().url(request.url)
        for ((name, value) in request.headers) {
            builder.addHeader(name, value)
        }
        val method = request.method.uppercase()
        val body = when {
            method == "GET" || method == "HEAD" -> null
            request.body.isNotEmpty() -> request.body.toRequestBody()
            method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody()
            else -> null
        }
        builder.method(method, body)
        try {
            client.newCall(builder.build()).execute().use { response ->
                val headerMap = LinkedHashMap<String, MutableList<String>>()
                val headers = response.headers
                for (i in 0 until headers.size) {
                    val name = headers.name(i)
                    val key = headerMap.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
                    headerMap.getOrPut(key) { ArrayList() }.add(headers.value(i))
                }
                val bytes = response.body?.bytes() ?: ByteArray(0)
                HttpResponse(
                    status = response.code,
                    headers = headerMap.mapValues { it.value.toList() },
                    body = bytes,
                )
            }
        } catch (e: IOException) {
            throw TransportException(
                message = "${e.javaClass.simpleName}: ${Redact.redact(e.message ?: "")}",
                cause = e,
            )
        }
    }

    override fun close() {
        try {
            client.dispatcher.executorService.shutdown()
        } catch (_: Exception) {
        }
        try {
            client.connectionPool.evictAll()
        } catch (_: Exception) {
        }
    }

    private fun hostOf(url: String): String? =
        try {
            URI(url).host
        } catch (_: Exception) {
            null
        }
}
