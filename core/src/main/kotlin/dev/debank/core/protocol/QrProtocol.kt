package dev.debank.core.protocol

import dev.debank.core.errors.ValidationException
import java.math.BigDecimal
import java.security.MessageDigest

data class PaymentQr(
    val format: String,
    val fields: Map<String, String>,
    val requisites: Map<String, String>,
    val amount: BigDecimal?,
    val hash: String,
)

/** GOST R 56042-2014 payment QR parsing from `qr.py`. */
object QrProtocol {
    private const val PREFIX = "ST0001"
    private val BASE64_QR_REGEX = Regex("^[A-Za-z0-9+/=]{16,}$")

    private val TO_PROVIDER_FIELD = mapOf(
        "name" to "addressee",
        "personalacc" to "bankAcnt",
        "bankname" to "bankName",
        "bic" to "bankBik",
        "correspacc" to "bankCorrAcnt",
        "payeeinn" to "inn",
        "kpp" to "kpp",
        "purpose" to "comment",
        "persacc" to "account",
    )

    fun isGostPaymentQr(qr: String): Boolean =
        qr.trim().uppercase().startsWith(PREFIX)

    fun looksResolvableQr(qr: String): Boolean {
        val text = qr.trim()
        if (text.isEmpty()) return false
        if (isGostPaymentQr(text)) return true
        val lower = text.lowercase()
        for (prefix in listOf("http://", "https://", "www.")) {
            if (lower.startsWith(prefix)) {
                return text.substring(prefix.length).isNotBlank()
            }
        }
        return BASE64_QR_REGEX.matches(text)
    }

    fun qrHash(qr: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(qr.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val b = byte.toInt() and 0xFF
            out.append("0123456789abcdef"[b shr 4])
            out.append("0123456789abcdef"[b and 0x0F])
        }
        return out.toString()
    }

    fun parsePaymentQr(qr: String): PaymentQr {
        val text = qr.trim()
        if (!isGostPaymentQr(text)) {
            throw ValidationException(
                "INVALID_QR",
                "not a GOST R 56042-2014 payment QR (must start with $PREFIX)",
            )
        }
        val firstBar = text.indexOf('|')
        val head = if (firstBar < 0) text else text.substring(0, firstBar)
        val rest = if (firstBar < 0) "" else text.substring(firstBar + 1)

        val fields = linkedMapOf<String, String>()
        if (rest.isNotEmpty()) {
            for (chunk in rest.split('|')) {
                val eq = chunk.indexOf('=')
                if (eq < 0) continue
                val key = chunk.substring(0, eq).trim()
                if (key.isEmpty()) continue
                fields[key] = chunk.substring(eq + 1)
            }
        }

        val requisites = linkedMapOf<String, String>()
        for ((key, value) in fields) {
            val target = TO_PROVIDER_FIELD[key.lowercase()] ?: continue
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) {
                requisites[target] = trimmed
            }
        }

        val rawSum = fields.entries
            .firstOrNull { it.key.lowercase() == "sum" }
            ?.value
            ?.trim()
            ?: ""
        val amount = if (isDecimal(rawSum)) {
            BigDecimal(rawSum).divide(BigDecimal(100))
        } else {
            null
        }
        return PaymentQr(
            format = head,
            fields = fields,
            requisites = requisites,
            amount = amount,
            hash = qrHash(text),
        )
    }

    private fun isDecimal(text: String): Boolean =
        text.isNotEmpty() && text.all { it.isDigit() }
}
