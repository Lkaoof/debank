package dev.debank.core.auth

import dev.debank.core.protocol.HttpRequest
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import dev.debank.core.transport.OkHttpEngine
import java.net.URI
import java.net.URLDecoder
import java.util.Collections
import okhttp3.mockwebserver.MockResponse

internal class RewritingTransport(
    private val baseUrl: String,
    private val engine: HttpEngine = OkHttpEngine(),
) : HttpEngine {
    val requests: MutableList<HttpRequest> = Collections.synchronizedList(mutableListOf())

    override suspend fun send(request: HttpRequest): HttpResponse {
        requests.add(request)
        return engine.send(request.copy(url = rewrite(request.url)))
    }

    override fun close() {
        engine.close()
    }

    fun requestsTo(path: String): List<HttpRequest> =
        synchronized(requests) { requests.filter { rawPath(it.url) == path } }

    private fun rewrite(url: String): String {
        val schemeEnd = url.indexOf("://")
        val pathStart = if (schemeEnd >= 0) url.indexOf('/', schemeEnd + 3) else url.indexOf('/')
        val pathAndQuery = if (pathStart >= 0) url.substring(pathStart) else "/"
        return baseUrl.trimEnd('/') + pathAndQuery
    }
}

internal fun rawPath(url: String): String = URI(url).rawPath

internal fun parseForm(raw: String): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    val result = LinkedHashMap<String, String>()
    for (pair in raw.split('&')) {
        if (pair.isEmpty()) continue
        val index = pair.indexOf('=')
        val key = URLDecoder.decode(if (index >= 0) pair.substring(0, index) else pair, Charsets.UTF_8)
        val value = URLDecoder.decode(if (index >= 0) pair.substring(index + 1) else "", Charsets.UTF_8)
        result[key] = value
    }
    return result
}

internal fun formOf(request: HttpRequest): Map<String, String> =
    parseForm(String(request.body, Charsets.UTF_8))

internal fun queryOf(request: HttpRequest): Map<String, String> =
    parseForm(URI(request.url).rawQuery ?: "")

internal fun ok(payloadJson: String): String = """{"resultCode":"OK","payload":$payloadJson}"""

internal fun jsonResponse(
    body: String,
    status: Int = 200,
    vararg headers: Pair<String, String>,
): MockResponse {
    val response = MockResponse()
        .setResponseCode(status)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
    for ((name, value) in headers) {
        response.addHeader(name, value)
    }
    return response
}

internal fun testState(now: Double = 1_700_000_000.0): SessionState = SessionState(
    deviceId = "DEVICE-ID",
    fingerprint = """{"tDeviceId":"DEVICE-ID"}""",
    sessionId = "session-1",
    accessToken = "access-1",
    refreshToken = "refresh-1",
    expiresIn = 7199,
    mintedAt = now,
    ssoCookies = mapOf("SSO_SESSION" to "sso", "api_sso_id" to "sso-id"),
)

internal const val TOKEN_JSON =
    """{"access_token":"access-2","refresh_token":"refresh-2","expires_in":7199,"mobile":{"sessionid":"session-2"}}"""

internal const val PING_CLIENT_JSON =
    """{"resultCode":"OK","payload":{"accessLevel":"CLIENT","portalSessionExpiresInSeconds":600}}"""
