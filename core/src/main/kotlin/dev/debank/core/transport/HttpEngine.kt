package dev.debank.core.transport

import dev.debank.core.protocol.HttpRequest

/** Raw HTTP response: status, multi-value headers (e.g. Set-Cookie) and body bytes. */
data class HttpResponse(
    val status: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
) {
    fun headerValues(name: String): List<String> =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: emptyList()

    val isSuccessful: Boolean get() = status in 200..299
}

/** Blocking/suspending HTTP boundary; the host injects the platform client (OkHttp). */
interface HttpEngine {
    suspend fun send(request: HttpRequest): HttpResponse

    /** Release resources (connection pool). */
    fun close() {}
}
