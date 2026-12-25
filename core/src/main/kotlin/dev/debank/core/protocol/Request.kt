package dev.debank.core.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.net.URI
import java.util.Locale

data class Credentials(
    val sessionId: String,
    val accessToken: String,
    val deviceId: String,
    val cookie: String = "",
)

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
)

fun nativeHeaders(host: String): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    headers["X-Lang"] = "ru"
    headers["Accept-Language"] = "ru"
    headers["Accept"] = Constants.JSON_ACCEPT
    headers["User-Agent"] = DeviceProfile.mobileUserAgent()
    if (hostnameOf(host) in Constants.STRICT_XAPP_HOSTS) {
        headers["X-App-Name"] = Constants.APP_NAME
        headers["X-App-Version"] = Constants.APP_VERSION
        headers["X-Platform"] = Constants.PLATFORM
    }
    return headers
}

fun nativeQuery(creds: Credentials): Map<String, String> {
    val query = linkedMapOf<String, String>()
    query.putAll(Constants.BASE_QUERY)
    query["sessionid"] = creds.sessionId
    query["deviceId"] = creds.deviceId
    query["oldDeviceId"] = creds.deviceId
    return query
}

fun wideCookie(cookies: Map<String, String>): String {
    val parts = mutableListOf<String>()
    for (name in Constants.WIDE_COOKIES) {
        val value = cookies[name]
        if (value != null) {
            parts.add("$name=$value")
        }
    }
    return parts.joinToString("; ")
}

fun encodeBody(kind: BodyKind, body: Any?): Pair<ByteArray, String?> = when (kind) {
    BodyKind.NONE -> Pair(ByteArray(0), null)
    BodyKind.JSON -> {
        val value = if (isPyTruthy(body)) body else emptyMap<String, Any?>()
        Pair(
            PyJson.dumps(value).toByteArray(Charsets.UTF_8),
            "application/json",
        )
    }
    BodyKind.FORM -> {
        val fields = linkedMapOf<String, String>()
        if (body is Map<*, *>) {
            for ((rawKey, value) in body) {
                val encoded = when (value) {
                    is Map<*, *>, is List<*>, is JsonObject, is JsonArray -> PyJson.dumps(value)
                    else -> pyStr(value)
                }
                fields[rawKey.toString()] = encoded
            }
        }
        Pair(
            PyUrl.encodeQuery(fields).toByteArray(Charsets.UTF_8),
            "application/x-www-form-urlencoded",
        )
    }
}

fun buildRequest(
    endpoint: Endpoint,
    creds: Credentials,
    query: Map<String, String> = emptyMap(),
    body: Any? = null,
): HttpRequest {
    var params = linkedMapOf<String, String>()
    params.putAll(endpoint.params)
    var headers = linkedMapOf<String, String>()
    if (endpoint.context == Context.NATIVE) {
        params = linkedMapOf()
        params.putAll(nativeQuery(creds))
        params.putAll(endpoint.params)
        headers = linkedMapOf()
        headers.putAll(nativeHeaders(endpoint.host))
    }
    params.putAll(query)
    headers.putAll(endpoint.headers)
    headers["Authorization"] = "Bearer ${creds.accessToken}"
    if (creds.cookie.isNotEmpty()) {
        headers["Cookie"] = creds.cookie
    }
    val (content, contentType) = encodeBody(endpoint.body, body)
    if (contentType != null) {
        headers["Content-Type"] = contentType
    }
    return HttpRequest(
        method = endpoint.method,
        url = "${endpoint.host}${endpoint.path}?${PyUrl.encodeQuery(params)}",
        headers = headers,
        body = content,
    )
}

private fun hostnameOf(host: String): String? = try {
    URI(host).host?.lowercase(Locale.ROOT)
} catch (_: Exception) {
    null
}

private fun isPyTruthy(value: Any?): Boolean = when (value) {
    null -> false
    is Boolean -> value
    is String -> value.isNotEmpty()
    is CharSequence -> value.isNotEmpty()
    is Number -> value.toDouble() != 0.0
    is Map<*, *> -> value.isNotEmpty()
    is Collection<*> -> value.isNotEmpty()
    is Array<*> -> value.isNotEmpty()
    is JsonNull -> false
    is JsonPrimitive -> when {
        value.isString -> value.content.isNotEmpty()
        value.booleanOrNull != null -> value.booleanOrNull == true
        else -> value.content.toBigDecimalOrNull()?.signum() != 0
    }
    is JsonArray -> value.isNotEmpty()
    is JsonObject -> value.isNotEmpty()
    else -> true
}

private fun pyStr(value: Any?): String = when (value) {
    null -> "None"
    is String -> value
    is Boolean -> if (value) "True" else "False"
    is JsonNull -> "None"
    is JsonElement -> PyJson.dumps(value)
    else -> value.toString()
}
