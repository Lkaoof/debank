package dev.debank.core.transport

/**
 * Masks credentials that may appear in URLs, forms, JSON bodies and exception
 * messages. Mirrors the Python transport's redaction and widens it to cover
 * login/credential fields as well.
 */
object Redact {
    private val jsonString = Regex(
        "(?i)(\"(?:sessionid|access_token|refresh_token|accessToken|refreshToken|code|token|phone|password|pin|secretValue)\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"",
    )

    private val jsonScalar = Regex(
        "(?i)(\"(?:sessionid|access_token|refresh_token|accessToken|refreshToken|code|token|phone|password|pin|secretValue)\"\\s*:\\s*)(?:-?\\d+(?:\\.\\d+)?|true|false)",
    )

    private val keyValue = Regex(
        "(?i)\\b(sessionid|access_token|refresh_token|accessToken|refreshToken|code|token|phone|password|pin|secretvalue)(\\s*=\\s*)(?:\"[^\"]*\"|'[^']*'|[^&\\s\"'`,;}\\]]+)",
    )

    private val bearer = Regex("(?i)\\b(Bearer\\s+)[A-Za-z0-9._~+/=-]+")

    fun redact(text: String): String {
        var result = jsonString.replace(text, "$1\"***\"")
        result = jsonScalar.replace(result, "$1\"***\"")
        result = keyValue.replace(result, "$1$2***")
        result = bearer.replace(result, "$1***")
        return result
    }
}
