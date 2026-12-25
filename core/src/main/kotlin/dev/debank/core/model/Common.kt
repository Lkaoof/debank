package dev.debank.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/** Currency as the bank describes it; [name] is an ISO code such as `RUB`. */
data class Currency(
    val name: String = "RUB",
    val code: Int? = null,
    val strCode: String? = null,
)

/** An amount with its currency code. */
data class Money(
    val value: BigDecimal,
    val currency: String = "RUB",
)

internal fun parseCurrency(element: JsonElement?): Currency? = when (element) {
    null, is JsonNull -> null
    is JsonPrimitive -> Currency(name = element.content.ifEmpty { "RUB" })
    is JsonObject -> Currency(
        name = element.str("name")?.ifEmpty { "RUB" } ?: "RUB",
        code = element["code"]?.intOrNull(),
        strCode = element.str("strCode", "str_code"),
    )
    else -> null
}

internal fun currencyName(element: JsonElement?): String = when (element) {
    null, is JsonNull -> "RUB"
    is JsonPrimitive -> element.content.ifEmpty { "RUB" }
    is JsonObject -> element.str("name")
        ?: element.str("strCode", "str_code")
        ?: "RUB"
    else -> "RUB"
}

/** Tolerant `Money` parser: accepts `{"value": ..., "currency": ...}` or a bare number. */
fun parseMoneyOrNull(element: JsonElement?): Money? {
    if (element == null || element is JsonNull) return null
    if (element is JsonPrimitive) {
        val amount = element.decimalOrNull() ?: return null
        return Money(amount, "RUB")
    }
    if (element is JsonObject) {
        val rawValue = element["value"] ?: element["amount"]
        val amount = rawValue.decimalOrNull() ?: return null
        return Money(amount, currencyName(element["currency"]))
    }
    return null
}

fun parseMoney(element: JsonElement?, default: BigDecimal = BigDecimal.ZERO): Money =
    parseMoneyOrNull(element) ?: Money(default)

/** A time range with Unix millisecond bounds. */
data class Period(
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(startMs <= endMs) { "Period start is after its end" }
    }

    companion object {
        private const val DAY_MS = 86_400_000L

        fun lastDays(days: Int, nowMs: Long = System.currentTimeMillis()): Period {
            val end = nowMs
            val start = end - days.toLong() * DAY_MS
            return Period(start, end)
        }
    }
}
