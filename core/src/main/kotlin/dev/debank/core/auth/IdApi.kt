package dev.debank.core.auth

import dev.debank.core.errors.ApiException
import dev.debank.core.errors.LoginException
import dev.debank.core.protocol.Envelope
import dev.debank.core.protocol.Oidc
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import dev.debank.core.transport.Redact
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val EXCERPT_LIMIT = 200

class IdApi(val transport: HttpEngine) {
    suspend fun authorize(
        deviceId: String,
        cookies: Map<String, String>,
    ): Pair<String, Map<String, String>> {
        val state = UUID.randomUUID().toString().uppercase()
        val response = transport.send(Oidc.authorizeRequest(deviceId, state, cookies))
        val data = parseJson(response)
        val cid = data.nonEmpty("cid")
            ?: throw LoginException("NO_CID", payloadShape(data))
        return cid to mergeSetCookies(cookies, response)
    }

    suspend fun step(
        cid: String,
        form: Map<String, String>,
        cookies: Map<String, String>,
    ): Pair<JsonObject, Map<String, String>> {
        val response = transport.send(Oidc.stepRequest(cid, form, cookies))
        val data = parseJson(response)
        return data to mergeSetCookies(cookies, response)
    }

    suspend fun exchangeCode(
        code: String,
        deviceId: String,
        cookies: Map<String, String>,
    ): Pair<TokenGrant, Map<String, String>> {
        val response = transport.send(Oidc.codeGrantRequest(code, deviceId, cookies))
        val grant = grantFrom(response)
        return grant to mergeSetCookies(cookies, response)
    }

    suspend fun refresh(state: SessionState): TokenGrant {
        val request = Oidc.refreshGrantRequest(
            state.refreshToken,
            state.deviceId,
            state.fingerprint,
            state.ssoCookies,
        )
        return grantFrom(transport.send(request))
    }

    private fun parseJson(response: HttpResponse): JsonObject {
        val text = String(response.body, Charsets.UTF_8)
        val element = try {
            parseStrictJson(text)
        } catch (_: Exception) {
            throw LoginException("HTTP_${response.status}", excerpt(text), response.status)
        }
        val obj = element as? JsonObject
            ?: throw LoginException("UNEXPECTED_RESPONSE", excerpt(text))
        val error = obj["error"].truthyScalar()
        if (error != null) {
            val message = obj["error_description"].nonEmptyScalar()
                ?: obj["errorMessage"].nonEmptyScalar()
                ?: ""
            throw LoginException(error, message, response.status)
        }
        return obj
    }

    private fun grantFrom(response: HttpResponse): TokenGrant {
        val data: JsonElement = try {
            Envelope.unwrap(response.status, response.body)
        } catch (e: ApiException) {
            throw LoginException(e.code, e.bankMessage, e.status)
        }
        val obj = data as? JsonObject
            ?: throw LoginException("NOT_A_TOKEN_RESPONSE", payloadShape(data))
        if (!obj.containsKey("access_token")) {
            throw LoginException("NOT_A_TOKEN_RESPONSE", payloadShape(data))
        }
        val accessToken = obj["access_token"].scalarOrNull()
            ?: throw LoginException("NOT_A_TOKEN_RESPONSE", payloadShape(data))
        val refreshToken = obj["refresh_token"].scalarOrNull()
        val expiresIn = obj["expires_in"].scalarOrNull()?.toIntOrNull()
        val sessionId = (obj["mobile"] as? JsonObject)?.get("sessionid").scalarOrNull()
        return TokenGrant(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresIn = expiresIn,
            sessionId = sessionId,
        )
    }
}

internal fun mergeSetCookies(
    cookies: Map<String, String>,
    response: HttpResponse,
): Map<String, String> {
    val merged = LinkedHashMap(cookies)
    for (header in response.headerValues("Set-Cookie")) {
        val pair = header.substringBefore(';')
        val equals = pair.indexOf('=')
        val name = (if (equals >= 0) pair.substring(0, equals) else pair).trim()
        val value = if (equals >= 0) pair.substring(equals + 1) else ""
        if (name.isEmpty()) continue
        if (value.isNotEmpty()) {
            merged[name] = value
        } else {
            merged.remove(name)
        }
    }
    return merged
}

private val JSON_NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")

/**
 * kotlinx.serialization's tree parser accepts a bare unquoted token such as
 * `boom` at the root as a JsonLiteral; Python's json.loads rejects that. Guard
 * the strictness explicitly so non-JSON error bodies keep their HTTP status.
 */
private fun parseStrictJson(text: String): JsonElement {
    val element = Json.parseToJsonElement(text)
    if (element is JsonPrimitive && element !is JsonNull && !element.isString) {
        val content = element.content
        val valid = content == "true" || content == "false" || JSON_NUMBER.matches(content)
        if (!valid) {
            throw IllegalArgumentException("invalid JSON literal")
        }
    }
    return element
}

internal fun JsonElement?.scalarOrNull(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.content
}

internal fun JsonElement?.nonEmptyScalar(): String? =
    scalarOrNull()?.takeIf { it.isNotEmpty() }

/** Python truthiness for `data.get('error')`: empty/false/zero/null are absent. */
private fun JsonElement?.truthyScalar(): String? {
    val value = scalarOrNull() ?: return null
    if (value.isEmpty() || value == "false" || value == "0") return null
    return value
}

internal fun JsonObject.nonEmpty(key: String): String? =
    this[key].nonEmptyScalar()

internal fun excerpt(text: String, limit: Int = EXCERPT_LIMIT): String {
    val safe = Redact.redact(text)
    return if (safe.length <= limit) safe else "${safe.take(limit)}… (+${safe.length - limit} chars)"
}

internal fun payloadShape(data: JsonElement): String = when (data) {
    is JsonObject -> excerpt(data.keys.sorted().joinToString(", "))
    is JsonArray -> "list"
    is JsonNull -> "NoneType"
    is JsonPrimitive -> when {
        data.isString -> "str"
        data.content == "true" || data.content == "false" -> "bool"
        data.content.contains('.') || data.content.contains('e', ignoreCase = true) -> "float"
        else -> "int"
    }
}
