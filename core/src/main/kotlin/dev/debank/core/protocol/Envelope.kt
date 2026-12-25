package dev.debank.core.protocol

import dev.debank.core.errors.ApiException
import dev.debank.core.errors.ConfirmationPendingException
import dev.debank.core.errors.PendingConfirmation
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.UnreadableResponseException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Response envelope handling mirrored from `tbank_api.protocol.envelope`. */
object Envelope {
    private val OK_CODES = setOf("ok", "0", "success", "")

    private val SESSION_EXPIRED_CODES = setOf(
        "NOT_AUTHORIZED",
        "SESSION_EXPIRED",
        "SESSION_NOT_FOUND",
        "NO_SESSION",
        "UNAUTHORIZED",
        "DEVICE_LINK_REMOVED",
        "REAUTH",
        "INVALID_SESSION",
        "invalid_grant",
        "invalid_token",
    )

    private val CONFIRMATION_CODES = setOf(
        "WAITING_CONFIRMATION",
        "CONFIRMATION_NEEDED",
        "CONFIRMATION_REQUIRED",
        "NEED_CONFIRMATION",
        "NEED_CONFIRM",
    )

    private val AUTH_STATUSES = setOf(401, 403)
    private val MESSAGE_KEYS = listOf(
        "errorMessage",
        "message",
        "error_description",
        "plainMessage",
        "detail",
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun unwrap(status: Int, body: ByteArray): JsonElement {
        val ok = status in 200..299
        val parsed: JsonElement = if (body.isEmpty()) {
            JsonNull
        } else {
            val text = body.toString(Charsets.UTF_8)
            // kotlinx.serialization accepts unquoted input like `<html>` as a bare
            // primitive even with isLenient=false; validate the JSON grammar first so
            // non-JSON success bodies become UnreadableResponseException like Python.
            if (!StrictJson.isValid(text)) {
                if (ok) {
                    throw UnreadableResponseException(
                        status,
                        "HTTP $status: unreadable body: ${excerpt(text)}",
                    )
                }
                throw statusError(status, text, null)
            }
            try {
                json.parseToJsonElement(text)
            } catch (_: Exception) {
                if (ok) {
                    throw UnreadableResponseException(
                        status,
                        "HTTP $status: unreadable body: ${excerpt(text)}",
                    )
                }
                throw statusError(status, text, null)
            }
        }

        if (parsed is JsonObject) {
            val code = firstTruthy(parsed["resultCode"], parsed["ResultCode"], parsed["error"])
                ?.let { pyStr(it) }
                ?: ""

            if (code.lowercase() !in OK_CODES) {
                val message = firstTruthy(
                    parsed["errorMessage"],
                    parsed["error_description"],
                    parsed["plainMessage"],
                )?.let { pyStr(it) } ?: ""
                if (code.uppercase() in CONFIRMATION_CODES) {
                    throw ConfirmationPendingException(code, message, pendingConfirmation(parsed))
                }
                if (isSessionError(code)) {
                    throw SessionExpiredException(code, message, status)
                }
                throw ApiException(code, message, status)
            }
            if (!ok) {
                throw statusError(status, "", parsed)
            }
            if (parsed.containsKey("payload")) {
                return parsed["payload"] ?: JsonNull
            }
            if (parsed.containsKey("result")) {
                return parsed["result"] ?: JsonNull
            }
            return parsed
        }
        if (!ok) {
            throw statusError(status, "", parsed)
        }
        return parsed
    }

    fun isSessionError(code: String): Boolean {
        val lowered = code.lowercase()
        return code in SESSION_EXPIRED_CODES || "session" in lowered || "authoriz" in lowered
    }

    private fun statusError(status: Int, raw: String, data: JsonElement?): ApiException {
        var message = ""
        if (data is JsonObject) {
            for (key in MESSAGE_KEYS) {
                val value = data[key]
                if (value != null && isTruthy(value)) {
                    message = pyStr(value)
                    break
                }
            }
            val errorCodeEl = data["errorCode"]
            if (errorCodeEl != null && isTruthy(errorCodeEl)) {
                val errorCode = pyStr(errorCodeEl)
                message = if (message.isNotEmpty()) "$errorCode: $message" else errorCode
            }
        }
        message = excerpt(message.ifEmpty { raw })
        return if (status in AUTH_STATUSES) {
            SessionExpiredException("HTTP_$status", message, status)
        } else {
            ApiException("HTTP_$status", message, status)
        }
    }

    private fun pendingConfirmation(data: JsonObject): PendingConfirmation {
        val types = mutableListOf<String>()
        val confirmations = data["confirmations"]
        if (confirmations is JsonArray) {
            for (item in confirmations) {
                types.add(pyStr(item))
            }
        }
        val confirmationType = if (types.isNotEmpty()) {
            types[0]
        } else {
            val value = data["confirmationType"]
            if (value != null && isTruthy(value)) pyStr(value) else ""
        }
        val confirmationData = data["confirmationData"] as? JsonObject
        val details = confirmationData?.get(confirmationType) as? JsonObject
        val ticket = data["operationTicket"]?.let { if (isTruthy(it)) pyStr(it) else "" } ?: ""
        val initialOperation = data["initialOperation"]?.let { if (isTruthy(it)) pyStr(it) else "pay" } ?: "pay"
        val codeLength = pyInt(details?.get("codeLength"))
        val paymentId = details?.get("paymentId")?.let { if (isTruthy(it)) pyStr(it) else "" } ?: ""
        return PendingConfirmation(
            ticket = ticket,
            initialOperation = initialOperation,
            confirmationType = confirmationType.ifEmpty { "SMSBYID" },
            codeLength = codeLength,
            paymentId = paymentId,
        )
    }

    private fun firstTruthy(vararg values: JsonElement?): JsonElement? {
        for (value in values) {
            if (value != null && isTruthy(value)) return value
        }
        return null
    }

    private fun isTruthy(element: JsonElement): Boolean = when (element) {
        is JsonNull -> false
        is JsonPrimitive -> when {
            element.isString -> element.content.isNotEmpty()
            element.booleanOrNull != null -> element.booleanOrNull == true
            else -> element.content.toBigDecimalOrNull()?.signum() != 0
        }
        is JsonArray -> element.isNotEmpty()
        is JsonObject -> element.isNotEmpty()
    }

    private fun pyStr(element: JsonElement): String = when (element) {
        is JsonNull -> "None"
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.booleanOrNull != null -> if (element.booleanOrNull == true) "True" else "False"
            else -> element.content
        }
        is JsonArray -> element.joinToString(", ", "[", "]") { pyStr(it) }
        is JsonObject -> element.entries.joinToString(", ", "{", "}") { (key, value) ->
            "'$key': ${pyStr(value)}"
        }
    }

    private fun pyInt(element: JsonElement?): Int {
        if (element == null || !isTruthy(element)) return 0
        if (element !is JsonPrimitive) return 0
        if (element.isString) return element.content.trim().toIntOrNull() ?: 0
        if (element.booleanOrNull != null) return if (element.booleanOrNull == true) 1 else 0
        return element.content.toBigDecimalOrNull()?.toInt() ?: 0
    }

    private fun excerpt(text: String, limit: Int = 200): String {
        val codePoints = text.codePointCount(0, text.length)
        if (codePoints <= limit) return text
        val end = text.offsetByCodePoints(0, limit)
        return text.substring(0, end) + "… (+${codePoints - limit} chars)"
    }
}

/** Strict RFC 8259 JSON grammar check (Python `json.loads` equivalent). */
private object StrictJson {
    fun isValid(text: String): Boolean {
        val parser = Parser(text)
        return try {
            parser.skipWhitespace()
            parser.parseValue()
            parser.skipWhitespace()
            parser.atEnd()
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private class Parser(private val text: String) {
        private var pos = 0
        private val length = text.length

        fun atEnd(): Boolean = pos == length

        fun skipWhitespace() {
            while (pos < length && text[pos] in " \t\r\n") pos++
        }

        fun parseValue() {
            skipWhitespace()
            require(pos < length) { "unexpected end" }
            when (val ch = text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true")
                'f' -> parseLiteral("false")
                'n' -> parseLiteral("null")
                else -> if (ch == '-' || ch in '0'..'9') parseNumber() else throw IllegalArgumentException("bad value")
            }
        }

        private fun parseObject() {
            pos++
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                require(peek() == '"') { "object key must be a string" }
                parseString()
                skipWhitespace()
                require(peek() == ':') { "expected colon" }
                pos++
                parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return
                    }
                    else -> throw IllegalArgumentException("expected , or }")
                }
            }
        }

        private fun parseArray() {
            pos++
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return
            }
            while (true) {
                parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return
                    }
                    else -> throw IllegalArgumentException("expected , or ]")
                }
            }
        }

        private fun parseString() {
            require(peek() == '"') { "expected string" }
            pos++
            while (pos < length) {
                val ch = text[pos++]
                when {
                    ch == '"' -> return
                    ch == '\\' -> {
                        require(pos < length) { "dangling escape" }
                        when (val esc = text[pos++]) {
                            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                            'u' -> {
                                require(pos + 4 <= length) { "short unicode escape" }
                                for (i in 0 until 4) {
                                    require(isHex(text[pos + i])) { "bad unicode escape" }
                                }
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape $esc")
                        }
                    }
                    ch.code < 0x20 -> throw IllegalArgumentException("raw control character")
                    else -> Unit
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber() {
            if (peek() == '-') pos++
            require(pos < length) { "unexpected end" }
            if (peek() == '0') {
                pos++
            } else {
                require(peek() in '1'..'9') { "bad number" }
                while (pos < length && text[pos] in '0'..'9') pos++
            }
            if (pos < length && text[pos] == '.') {
                pos++
                require(pos < length && text[pos] in '0'..'9') { "bad fraction" }
                while (pos < length && text[pos] in '0'..'9') pos++
            }
            if (pos < length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < length && (text[pos] == '+' || text[pos] == '-')) pos++
                require(pos < length && text[pos] in '0'..'9') { "bad exponent" }
                while (pos < length && text[pos] in '0'..'9') pos++
            }
        }

        private fun parseLiteral(literal: String) {
            require(text.startsWith(literal, pos)) { "bad literal" }
            pos += literal.length
        }

        private fun peek(): Char {
            require(pos < length) { "unexpected end" }
            return text[pos]
        }

        private fun isHex(ch: Char): Boolean =
            ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
    }
}
