package dev.debank.core.api

import dev.debank.core.auth.SessionManager
import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.errors.TBankException
import dev.debank.core.protocol.Credentials
import dev.debank.core.protocol.Endpoint
import dev.debank.core.protocol.Endpoints
import dev.debank.core.protocol.Envelope
import dev.debank.core.protocol.HttpRequest
import dev.debank.core.protocol.Pdf
import dev.debank.core.protocol.buildRequest
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

data class BytesResponse(
    val status: Int,
    val body: ByteArray,
    val contentType: String? = null,
)

class ApiCaller(
    val transport: HttpEngine,
    val sessions: SessionManager,
    val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** Runs CPU-bound response parsing/mapping away from the caller's dispatcher (Main). */
    suspend fun <T> offMain(block: () -> T): T = withContext(workDispatcher) { block() }

    suspend fun getJson(
        endpoint: Endpoint,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
    ): JsonElement {
        val response = send(endpoint, query, body)
        return offMain { Envelope.unwrap(response.status, response.body) }
    }

    suspend fun getBytes(
        endpoint: Endpoint,
        query: Map<String, String> = emptyMap(),
    ): ByteArray = getBytesResponse(endpoint, query).body

    /** Downloads a PDF endpoint and rejects non-PDF payloads with safe diagnostics. */
    suspend fun getPdf(
        endpoint: Endpoint,
        query: Map<String, String> = emptyMap(),
    ): ByteArray {
        val response = getBytesResponse(endpoint, query)
        if (!Pdf.isPdf(response.body)) {
            throw InvalidPdfException(
                shape = Pdf.describe(response.body),
                httpStatus = response.status,
                contentType = response.contentType,
            )
        }
        return response.body
    }

    suspend fun getBytesResponse(
        endpoint: Endpoint,
        query: Map<String, String> = emptyMap(),
    ): BytesResponse {
        val response = send(endpoint, query, null)
        if (!response.isSuccessful) {
            Envelope.unwrap(response.status, response.body)
        }
        // Some BFF endpoints answer 200 with an error envelope instead of a binary body.
        // Unwrap so the bank code/message surfaces as an ApiException rather than as a
        // confusing "not a PDF" error downstream.
        if (looksLikeJsonObject(response.body)) {
            Envelope.unwrap(response.status, response.body)
            throw UnexpectedResponseException(endpoint.path, "unexpected JSON response")
        }
        return BytesResponse(
            status = response.status,
            body = response.body,
            contentType = safeContentType(response),
        )
    }

    private fun safeContentType(response: HttpResponse): String? {
        val raw = response.headerValues("Content-Type").firstOrNull() ?: return null
        val base = raw.substringBefore(';').trim().lowercase()
        if (base.isEmpty() || base.length > 80 || !base.matches(CONTENT_TYPE)) return null
        return base
    }

    private fun looksLikeJsonObject(body: ByteArray): Boolean {
        var index = 0
        if (
            body.size >= 3 &&
            body[0] == 0xEF.toByte() &&
            body[1] == 0xBB.toByte() &&
            body[2] == 0xBF.toByte()
        ) {
            index = 3
        }
        while (index < body.size && body[index].toInt().toChar().isWhitespace()) index++
        if (index >= body.size) return false
        val first = body[index].toInt().toChar()
        return first == '{' || first == '['
    }

    private companion object {
        val CONTENT_TYPE = Regex("^[a-z0-9.+/_-]+$")
    }

    suspend fun sendOnce(build: (Credentials) -> HttpRequest): HttpResponse {
        val credentials = sessions.ensureClientLevel()
        return transport.send(build(credentials))
    }

    private suspend fun send(
        endpoint: Endpoint,
        query: Map<String, String>,
        body: Any?,
    ): HttpResponse {
        val credentials = if (endpoint.clientLevel) {
            sessions.ensureClientLevel()
        } else {
            sessions.ensureFresh()
        }
        var response = transport.send(
            buildRequest(endpoint, credentials, query = query, body = body)
        )
        if (response.status == 403) {
            val raised = sessions.raiseLevel()
            if (raised != credentials) {
                response = transport.send(
                    buildRequest(endpoint, raised, query = query, body = body)
                )
            }
        }
        return response
    }
}
