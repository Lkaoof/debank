package dev.debank.core.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Python-compatible `json.dumps(value, ensure_ascii=False)`: default separators
 * are `", "` and `": "`, map insertion order is preserved, non-ASCII is emitted
 * literally and dictionary keys are not sorted.
 */
object PyJson {
    fun dumps(value: Any?): String = encode(value, ", ", ": ")

    internal fun dumpsCompact(value: Any?): String = encode(value, ",", ":")

    private fun encode(value: Any?, itemSep: String, keySep: String): String = when (value) {
        null -> "null"
        is JsonElement -> encodeJsonElement(value, itemSep, keySep)
        is String -> quoteString(value)
        is Char -> quoteString(value.toString())
        is Boolean -> if (value) "true" else "false"
        is Byte, is Short, is Int, is Long -> value.toString()
        is BigInteger -> value.toString()
        is BigDecimal -> value.toPlainString()
        is Double -> formatDouble(value)
        is Float -> formatFloat(value)
        is Map<*, *> -> value.entries.joinToString(itemSep, "{", "}") { (key, item) ->
            quoteString(mapKey(key)) + keySep + encode(item, itemSep, keySep)
        }
        is Iterable<*> -> value.joinToString(itemSep, "[", "]") { encode(it, itemSep, keySep) }
        is Array<*> -> value.joinToString(itemSep, "[", "]") { encode(it, itemSep, keySep) }
        is IntArray -> value.joinToString(itemSep, "[", "]")
        is LongArray -> value.joinToString(itemSep, "[", "]")
        is ShortArray -> value.joinToString(itemSep, "[", "]")
        is ByteArray -> value.joinToString(itemSep, "[", "]")
        is DoubleArray -> value.joinToString(itemSep, "[", "]") { formatDouble(it) }
        is FloatArray -> value.joinToString(itemSep, "[", "]") { formatFloat(it) }
        is BooleanArray -> value.joinToString(itemSep, "[", "]") { if (it) "true" else "false" }
        else -> throw IllegalArgumentException(
            "Object of type ${value::class.java.simpleName} is not JSON serializable"
        )
    }

    private fun encodeJsonElement(
        element: JsonElement,
        itemSep: String,
        keySep: String,
    ): String = when (element) {
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) quoteString(element.content) else element.content
        is JsonArray -> element.joinToString(itemSep, "[", "]") {
            encodeJsonElement(it, itemSep, keySep)
        }
        is JsonObject -> element.entries.joinToString(itemSep, "{", "}") { (key, item) ->
            quoteString(key) + keySep + encodeJsonElement(item, itemSep, keySep)
        }
        else -> encode(element, itemSep, keySep)
    }

    private fun mapKey(key: Any?): String = when (key) {
        null -> "null"
        is String -> key
        is Boolean -> if (key) "true" else "false"
        is Double -> formatDouble(key)
        is Float -> formatFloat(key)
        else -> key.toString()
    }

    private fun quoteString(s: String): String {
        val out = StringBuilder(s.length + 2)
        out.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch < ' ') {
                    out.append("\\u")
                    appendHex4(out, ch.code)
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    private fun appendHex4(out: StringBuilder, code: Int) {
        val hex = "0123456789abcdef"
        for (shift in 12 downTo 0 step 4) {
            out.append(hex[(code shr shift) and 0xF])
        }
    }

    private fun formatDouble(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value == Double.POSITIVE_INFINITY) return "Infinity"
        if (value == Double.NEGATIVE_INFINITY) return "-Infinity"
        if (value == 0.0) return if (1.0 / value < 0) "-0.0" else "0.0"
        return formatFiniteDecimal(BigDecimal.valueOf(value))
    }

    private fun formatFloat(value: Float): String {
        if (value.isNaN()) return "NaN"
        if (value == Float.POSITIVE_INFINITY) return "Infinity"
        if (value == Float.NEGATIVE_INFINITY) return "-Infinity"
        if (value == 0.0f) return if (1.0f / value < 0) "-0.0" else "0.0"
        return formatFiniteDecimal(BigDecimal(value.toString()))
    }

    /** Formats a non-zero decimal the way Python's float `repr` does. */
    private fun formatFiniteDecimal(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        val negative = stripped.signum() < 0
        val absValue = stripped.abs()
        val digits = absValue.unscaledValue().toString()
        val exponent = digits.length - 1 - absValue.scale()
        val sign = if (negative) "-" else ""
        if (exponent < -4 || exponent >= 16) {
            val mantissa = if (digits.length == 1) {
                digits
            } else {
                digits.substring(0, 1) + "." + digits.substring(1)
            }
            val expSign = if (exponent >= 0) "+" else "-"
            val expAbs = kotlin.math.abs(exponent).toString().padStart(2, '0')
            return "$sign${mantissa}e$expSign$expAbs"
        }
        val plain = absValue.toPlainString()
        return sign + (if (plain.contains('.')) plain else "$plain.0")
    }
}
