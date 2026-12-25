package dev.debank.cli

import dev.debank.core.api.payFields
import dev.debank.core.model.Operation
import dev.debank.core.model.Provider
import dev.debank.core.model.ProviderField
import dev.debank.core.model.Recipient
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Format {
    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    fun money(value: BigDecimal, currency: String = "RUB"): String =
        value.setScale(2, RoundingMode.HALF_UP).toPlainString() + " " + currency.ifEmpty { "RUB" }

    fun maskCard(number: String): String {
        val digits = number.filter { it.isDigit() }
        return when {
            digits.length >= 4 -> "**** " + digits.takeLast(4)
            number.isBlank() -> "—"
            else -> "****"
        }
    }

    fun formatTime(ms: Long?): String =
        if (ms == null) "—" else timeFormatter.format(Instant.ofEpochMilli(ms))

    fun formatIso(epochSeconds: Double): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(epochSeconds.toLong()))

    fun signedAmount(op: Operation): String {
        val sign = if (op.isDebit) "-" else "+"
        return sign + money(op.amount.value, op.amount.currency)
    }

    fun recipientLine(index: Int, recipient: Recipient): String = buildString {
        append("[$index] bank=")
        append(recipient.bankName.ifEmpty { "(unknown bank)" })
        if (recipient.bankId.isNotEmpty()) append(" (id=${recipient.bankId})")
        append(" default=")
        append(if (recipient.isDefaultBank) "yes" else "no")
        append(" type=")
        append(if (recipient.isTbank) "T-Bank" else "SBP")
        append(" name=")
        append(recipient.maskedName.ifEmpty { "(hidden)" })
        append(" workflowType=")
        append(recipient.workflowType.ifEmpty { "—" })
        append(" pointerLinkId=")
        append(recipient.pointerLinkId.ifEmpty { "—" })
        append(" bankMemberId=")
        append(recipient.bankMemberId?.takeIf { it.isNotEmpty() } ?: "—")
    }

    fun providerLine(provider: Provider): String =
        "- ${provider.id.ifEmpty { "(no id)" }} — ${provider.name.ifEmpty { "(no name)" }}"

    fun fieldLine(field: ProviderField): String = buildString {
        append("    - ")
        append(field.id)
        if (field.name.isNotEmpty()) append(" (${field.name})")
        append(" required=")
        append(if (field.required) "yes" else "no")
        if (field.type.isNotEmpty()) append(" type=${field.type}")
        if (field.regexp.isNotEmpty()) append(" regexp=${field.regexp}")
        if (field.defaultValue.isNotEmpty()) append(" default=${field.defaultValue}")
        if (field.hint.isNotEmpty()) append(" hint=${field.hint}")
    }

    fun providerFieldLines(provider: Provider): List<String> {
        val fields = payFields(provider).filter { it.visible }
        if (fields.isEmpty()) return listOf("  fields: (none)")
        return listOf("  fields:") + fields.map(::fieldLine)
    }

    fun summaryLines(summary: AttemptSummary, key: String): List<String> = listOf(
        "Payment summary",
        "  Recipient: ${summary.recipient}",
        "  Source account: ${summary.sourceAccount}",
        "  Amount: ${summary.amount}",
        "  Commission: ${summary.commission}",
        "  Total: ${summary.total}",
        "  Idempotency key: $key",
    )
}
