package dev.debank.core.api

import dev.debank.core.auth.MemorySessionStore
import dev.debank.core.auth.SessionState
import dev.debank.core.client.TBankClient
import dev.debank.core.protocol.DeviceProfile
import dev.debank.core.protocol.HttpRequest
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.Closeable
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Collections

internal const val SESSION_ID = "session-1"
internal const val ACCESS_TOKEN = "access-1"
internal const val DEVICE_ID = "DEVICE-ID"
internal const val SOURCE = "0000000000"
internal const val TEST_NOW = 1_700_000_000.0

internal fun readResource(path: String): String =
    MockWebServerEngine::class.java.getResourceAsStream(path)?.use {
        it.readBytes().toString(Charsets.UTF_8)
    } ?: error("missing test resource $path")

internal fun readJsonResource(path: String): JsonObject =
    Json.parseToJsonElement(readResource(path)).jsonObject

internal fun parseJson(text: String): JsonElement = Json.parseToJsonElement(text)

internal fun okBody(payload: JsonElement): String =
    """{"resultCode":"OK","payload":${payload.toString()}}"""

internal fun okBody(payloadJson: String): String =
    """{"resultCode":"OK","payload":$payloadJson}"""

internal fun jsonResponse(body: String): MockResponse =
    MockResponse().setResponseCode(200).also { it.setBody(body) }

internal fun okResponse(payload: JsonElement): MockResponse = jsonResponse(okBody(payload))

internal fun okResponseJson(payloadJson: String): MockResponse = jsonResponse(okBody(payloadJson))

internal fun errorResponse(status: Int, body: String): MockResponse =
    MockResponse().setResponseCode(status).also { it.setBody(body) }

internal fun parseForm(body: String): Map<String, String> {
    if (body.isEmpty()) return emptyMap()
    val result = linkedMapOf<String, String>()
    for (part in body.split("&")) {
        if (part.isEmpty()) continue
        val index = part.indexOf('=')
        val rawKey = if (index >= 0) part.substring(0, index) else part
        val rawValue = if (index >= 0) part.substring(index + 1) else ""
        result[URLDecoder.decode(rawKey, Charsets.UTF_8)] =
            URLDecoder.decode(rawValue, Charsets.UTF_8)
    }
    return result
}

internal fun parseQuery(uri: URI): Map<String, String> {
    val raw = uri.rawQuery ?: return emptyMap()
    return parseForm(raw)
}

internal fun toJsonElement(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJsonElement(v) })
    is Iterable<*> -> JsonArray(value.map { toJsonElement(it) })
    else -> JsonPrimitive(value.toString())
}

internal inline fun <reified T : Throwable> expectThrows(block: () -> Unit): T {
    try {
        block()
    } catch (error: Throwable) {
        if (error is T) return error
        throw AssertionError("expected ${T::class.java.simpleName}, got $error", error)
    }
    throw AssertionError("expected ${T::class.java.simpleName} but nothing was thrown")
}

internal suspend inline fun <reified T : Throwable> expectThrowsSuspend(
    block: suspend () -> Unit,
): T {
    try {
        block()
    } catch (error: Throwable) {
        if (error is T) return error
        throw AssertionError("expected ${T::class.java.simpleName}, got $error", error)
    }
    throw AssertionError("expected ${T::class.java.simpleName} but nothing was thrown")
}

internal data class TestRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    fun form(): Map<String, String> = parseForm(body)
}

internal class MockWebServerEngine(private val server: MockWebServer) : HttpEngine {
    override suspend fun send(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val original = URI(request.url)
        val origin = server.url("/").toString().trimEnd('/')
        val path = original.rawPath ?: "/"
        val query = original.rawQuery?.let { "?$it" } ?: ""
        val target = "$origin$path$query"
        val connection = URI(target).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = request.method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        for ((name, value) in request.headers) {
            connection.setRequestProperty(name, value)
        }
        val hasBody = request.method != "GET" && request.method != "HEAD"
        connection.doOutput = hasBody
        if (hasBody) {
            connection.outputStream.use { it.write(request.body) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.use { it.readBytes() } ?: ByteArray(0)
        val responseHeaders = connection.headerFields
            .filterKeys { it != null }
            .mapValues { it.value.toList() }
        connection.disconnect()
        HttpResponse(status = status, headers = responseHeaders, body = body)
    }
}

internal class TestBank(
    private val fixedClock: Double = TEST_NOW,
    workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Closeable {
    val server = MockWebServer()
    val engine = MockWebServerEngine(server)
    val requests: MutableList<TestRequest> = Collections.synchronizedList(mutableListOf())
    @Volatile
    private var handler: (TestRequest) -> MockResponse = {
        errorResponse(404, """{"resultCode":"NOT_FOUND"}""")
    }
    val client: TBankClient

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: "/"
                val httpUrl = request.requestUrl
                val cleanPath = httpUrl?.encodedPath ?: path.substringBefore('?')
                val query = if (httpUrl != null) {
                    val map = linkedMapOf<String, String>()
                    for (name in httpUrl.queryParameterNames) {
                        httpUrl.queryParameter(name)?.let { map[name] = it }
                    }
                    map
                } else {
                    parseQuery(URI("http://localhost$path"))
                }
                val headers = linkedMapOf<String, String>()
                for (i in 0 until request.headers.size) {
                    headers[request.headers.name(i)] = request.headers.value(i)
                }
                val body = try {
                    request.body.readUtf8()
                } catch (_: Exception) {
                    ""
                }
                val parsed = TestRequest(
                    method = request.method ?: "GET",
                    path = cleanPath,
                    query = query,
                    headers = headers,
                    body = body,
                )
                requests.add(parsed)
                if (cleanPath == "/v1/ping") {
                    return okResponseJson(
                        """{"accessLevel":"CLIENT","portalSessionExpiresInSeconds":600}"""
                    )
                }
                return handler(parsed)
            }
        }
        server.start()
        val state = SessionState(
            deviceId = DEVICE_ID,
            fingerprint = """{"tDeviceId":"$DEVICE_ID"}""",
            sessionId = SESSION_ID,
            accessToken = ACCESS_TOKEN,
            refreshToken = "refresh-1",
            mintedAt = fixedClock,
            ssoCookies = mapOf("SSO_SESSION" to "sso", "api_sso_id" to "sso-id"),
        )
        val store = MemorySessionStore(state)
        client = TBankClient(
            transport = engine,
            store = store,
            deviceProfile = DeviceProfile(),
            clock = { fixedClock },
            workDispatcher = workDispatcher,
        )
    }

    fun route(handler: (TestRequest) -> MockResponse) {
        this.handler = handler
    }

    fun requestsTo(path: String, method: String? = null): List<TestRequest> =
        requests.filter { it.path == path && (method == null || it.method == method) }

    override fun close() {
        server.shutdown()
    }
}

internal fun JsonObject.string(key: String): String =
    (this[key] as JsonPrimitive).content

internal fun JsonObject.intValue(key: String): Int =
    (this[key] as JsonPrimitive).content.toInt()

internal fun JsonObject.decimalValue(key: String): BigDecimal =
    BigDecimal((this[key] as JsonPrimitive).content)

internal fun Map<String, Any?>.without(key: String): Map<String, Any?> =
    filterKeys { it != key }

internal fun encodeForDebug(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)
