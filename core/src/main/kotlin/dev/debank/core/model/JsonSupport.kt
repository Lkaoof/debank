package dev.debank.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.time.Instant

/** Text content of a JSON primitive, accepting numbers and booleans as strings like Pydantic. */
internal fun JsonElement?.textOrNull(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> content
    else -> null
}

/** First present, non-null value among [keys] as a string. */
internal fun JsonObject.str(vararg keys: String): String? {
    for (key in keys) {
        val value = this[key]
        if (value != null && value !is JsonNull) {
            val text = value.textOrNull()
            if (text != null) return text
        }
    }
    return null
}

internal fun JsonObject.strOrEmpty(vararg keys: String): String = str(*keys) ?: ""

internal fun JsonElement?.decimalOrNull(): BigDecimal? {
    val text = textOrNull()?.trim() ?: return null
    if (text.isEmpty()) return null
    return try {
        BigDecimal(text)
    } catch (_: NumberFormatException) {
        null
    }
}

internal fun JsonElement?.intOrNull(): Int? {
    val decimal = decimalOrNull() ?: return null
    return try {
        decimal.toInt()
    } catch (_: ArithmeticException) {
        null
    }
}

internal fun JsonElement?.longOrNull(): Long? {
    val decimal = decimalOrNull() ?: return null
    return try {
        decimal.toLong()
    } catch (_: ArithmeticException) {
        null
    }
}

internal fun JsonElement?.boolOrNull(): Boolean? {
    if (this == null || this is JsonNull) return null
    val text = textOrNull()?.trim()?.lowercase() ?: return null
    return when (text) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

internal fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
    this[key]?.boolOrNull() ?: default

internal fun JsonObject.obj(vararg keys: String): JsonObject? {
    for (key in keys) {
        val value = this[key]
        if (value is JsonObject) return value
    }
    return null
}

internal fun JsonObject.arr(vararg keys: String): JsonArray? {
    for (key in keys) {
        val value = this[key]
        if (value is JsonArray) return value
    }
    return null
}

internal fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }

/** Pydantic's `BankTime`: an object with `milliseconds`, a numeric timestamp, or an ISO string. */
internal fun parseBankTime(element: JsonElement?): Long? {
    if (element == null || element is JsonNull) return null
    if (element is JsonObject) {
        return (element["milliseconds"] ?: element["millis"]).longOrNull()
    }
    if (element is JsonPrimitive) {
        val text = element.content.trim()
        text.toLongOrNull()?.let { return it }
        try {
            return Instant.parse(text).toEpochMilli()
        } catch (_: RuntimeException) {
        }
        try {
            return java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: RuntimeException) {
        }
        try {
            return java.time.LocalDateTime.parse(text)
                .toInstant(java.time.ZoneOffset.ofHours(3))
                .toEpochMilli()
        } catch (_: RuntimeException) {
        }
    }
    return null
}
