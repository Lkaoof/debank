package dev.debank.core.protocol

import dev.debank.core.errors.ValidationException
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** Phone/amount normalization mirrored from `formats.py`. */
object Formats {
    private val KOPECK = BigDecimal("0.01")

    fun normalizePhone(phone: String): String {
        var digits = phone.filter { it.isDigit() }
        if (digits.length == 11 && digits.startsWith("8")) {
            digits = "7" + digits.substring(1)
        } else if (digits.length == 10 && digits.startsWith("9")) {
            digits = "7$digits"
        }
        if (digits.length != 11 || !digits.startsWith("7")) {
            throw ValidationException(
                "INVALID_PHONE",
                "not a Russian mobile number: ${describe(phone)}",
            )
        }
        return "+$digits"
    }

    fun normalizeAmount(value: Any?): BigDecimal {
        val raw = when (value) {
            null -> throw invalidNumber(value)
            is BigDecimal -> value
            is BigInteger -> BigDecimal(value)
            is Byte, is Short, is Int, is Long -> BigDecimal(value.toString())
            is Double -> parseDecimal(value.toString(), value)
            is Float -> parseDecimal(value.toString(), value)
            is Boolean -> throw invalidNumber(value)
            is String -> parseDecimal(value.trim(), value)
            is JsonPrimitive -> if (value.isString) {
                parseDecimal(value.content.trim(), value.content)
            } else {
                parseDecimal(value.content, value.content)
            }
            else -> parseDecimal(value.toString(), value)
        }
        if (raw.signum() <= 0) {
            throw ValidationException(
                "INVALID_AMOUNT",
                "amount must be positive and finite: ${describe(value)}",
            )
        }
        return raw.setScale(KOPECK.scale(), RoundingMode.HALF_UP)
    }

    fun wireAmount(amount: BigDecimal): Any {
        val normalized = normalizeAmount(amount)
        return if (normalized.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) == 0) {
            normalized.toBigIntegerExact().toLong()
        } else {
            normalized.toDouble()
        }
    }

    private fun parseDecimal(text: String, original: Any?): BigDecimal = try {
        BigDecimal(text)
    } catch (_: NumberFormatException) {
        throw invalidNumber(original)
    }

    private fun invalidNumber(value: Any?): ValidationException =
        ValidationException("INVALID_AMOUNT", "not a number: ${describe(value)}")

    private fun describe(value: Any?): String = when (value) {
        null -> "None"
        is String -> "'${value.replace("\\", "\\\\").replace("'", "\\'")}'"
        is Boolean -> if (value) "True" else "False"
        else -> value.toString()
    }
}
