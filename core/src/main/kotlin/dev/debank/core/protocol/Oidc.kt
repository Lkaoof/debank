package dev.debank.core.protocol

import java.util.Base64

/** OIDC conversation/token requests mirrored from `oidc.py`. */
object Oidc {
    const val REDIRECT_URI = "mobile://"

    private const val AUTHORIZE_PATH = "/auth/authorize"
    private const val STEP_PATH = "/auth/step"
    private const val TOKEN_PATH = "/auth/token/mobile"
    private const val FORM = "application/x-www-form-urlencoded"

    private val CLAIMS: String = PyJson.dumpsCompact(
        linkedMapOf(
            "id_token" to linkedMapOf(
                "given_name" to linkedMapOf("essential" to true),
                "phone_number" to linkedMapOf("essential" to true),
                "picture" to linkedMapOf("essential" to true),
                "api_sso_id" to linkedMapOf("essential" to true),
            )
        )
    )

    private val CONVERSATION_QUERY: Map<String, String> = linkedMapOf(
        "ccc" to "true",
        "cpswc" to "true",
    )

    private val CONVERSATION_HEADERS: Map<String, String> = linkedMapOf(
        "Accept" to "application/json",
        "User-Agent" to Constants.OAUTH_USER_AGENT,
    )

    private val TOKEN_HEADERS: Map<String, String> = linkedMapOf(
        "Authorization" to (
            "Basic " + Base64.getEncoder().encodeToString(
                "${Constants.CLIENT_ID}:".toByteArray(Charsets.UTF_8)
            )
        ),
        "Accept" to "application/json",
        "X-SSO-No-Adapter" to "true",
        "Content-Type" to FORM,
        "User-Agent" to Constants.OAUTH_USER_AGENT,
    )

    private val REFRESH_HEADERS: Map<String, String> = linkedMapOf<String, String>().apply {
        putAll(TOKEN_HEADERS)
        put("x-lang", "ru")
    }

    fun cookieHeader(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun authorizeRequest(
        deviceId: String,
        state: String,
        cookies: Map<String, String>,
    ): HttpRequest {
        val query = linkedMapOf(
            "claims" to CLAIMS,
            "client_version" to Constants.CLIENT_VERSION,
            "state" to state,
            "redirect_uri" to REDIRECT_URI,
            "response_type" to "code",
            "cpswc" to "true",
            "device_id" to deviceId,
            "client_id" to Constants.CLIENT_ID,
            "ccc" to "true",
            "response_mode" to "json",
            "display" to "json",
            "vendor" to Constants.VENDOR,
        )
        return request(
            "GET",
            AUTHORIZE_PATH,
            query,
            CONVERSATION_HEADERS,
            cookieHeader(cookies),
            null,
        )
    }

    fun stepRequest(
        cid: String,
        form: Map<String, String>,
        cookies: Map<String, String>,
    ): HttpRequest {
        val query = linkedMapOf<String, String>()
        query["cid"] = cid
        query.putAll(CONVERSATION_QUERY)
        return request(
            "POST",
            STEP_PATH,
            query,
            CONVERSATION_HEADERS,
            cookieHeader(cookies),
            form,
        )
    }

    fun codeGrantRequest(
        code: String,
        deviceId: String,
        cookies: Map<String, String>,
    ): HttpRequest {
        val form = linkedMapOf(
            "device_id" to deviceId,
            "client_version" to Constants.CLIENT_VERSION,
            "grant_type" to "authorization_code",
            "appVersion" to Constants.APP_VERSION,
            "origin" to Constants.ORIGIN,
            "vendor" to Constants.VENDOR,
            "code" to code,
            "platform" to Constants.PLATFORM,
            "appName" to Constants.APP_NAME,
            "redirect_uri" to REDIRECT_URI,
        )
        return request(
            "POST",
            TOKEN_PATH,
            CONVERSATION_QUERY,
            TOKEN_HEADERS,
            cookieHeader(cookies),
            form,
        )
    }

    fun refreshGrantRequest(
        refreshToken: String,
        deviceId: String,
        fingerprint: String,
        ssoCookies: Map<String, String>,
    ): HttpRequest {
        val form = linkedMapOf(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
            "device_id" to deviceId,
            "appName" to Constants.APP_NAME,
            "appVersion" to Constants.APP_VERSION,
            "origin" to Constants.ORIGIN,
            "platform" to Constants.PLATFORM,
            "vendor" to Constants.VENDOR,
            "client_version" to Constants.CLIENT_VERSION,
            "fingerprint" to fingerprint,
        )
        return request(
            "POST",
            TOKEN_PATH,
            emptyMap(),
            REFRESH_HEADERS,
            wideCookie(ssoCookies),
            form,
        )
    }

    private fun request(
        method: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        cookie: String,
        form: Map<String, String>?,
    ): HttpRequest {
        val allHeaders = linkedMapOf<String, String>()
        allHeaders.putAll(headers)
        if (form != null) {
            allHeaders["Content-Type"] = FORM
        }
        if (cookie.isNotEmpty()) {
            allHeaders["Cookie"] = cookie
        }
        val url = if (query.isNotEmpty()) {
            "${Constants.ID_API}$path?${PyUrl.encodeQuery(query)}"
        } else {
            "${Constants.ID_API}$path"
        }
        val body = if (form != null) {
            PyUrl.encodeQuery(form).toByteArray(Charsets.UTF_8)
        } else {
            ByteArray(0)
        }
        return HttpRequest(method = method, url = url, headers = allHeaders, body = body)
    }
}
