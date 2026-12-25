package dev.debank.app.feature.payments

import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.util.MoneyFormat
import java.math.BigDecimal

private val RUB_AMOUNT_REGEX = Regex("^\\d+(?:[.,]\\d{1,2})?$")

/**
 * Parses a user-entered ruble amount. Accepts "100", "100,50", "100.50" and
 * amounts with spaces as digit grouping. Returns null for non-positive values,
 * more than two fraction digits or any other malformed input.
 */
fun parseRubAmountInput(text: String): BigDecimal? {
    val normalized = buildString(text.length) {
        for (ch in text) {
            if (ch.isWhitespace() || ch == '\u00A0' || ch == '\u202F') continue
            append(ch)
        }
    }
    if (normalized.isEmpty() || !RUB_AMOUNT_REGEX.matches(normalized)) return null
    val value = try {
        BigDecimal(normalized.replace(',', '.'))
    } catch (_: NumberFormatException) {
        return null
    }
    if (value.signum() <= 0) return null
    return value
}

/** Formats integer kopecks as a ruble amount, e.g. `1 000,00 ₽`. */
fun formatMinor(minor: Long): String = MoneyFormat.formatMinor(minor, "RUB")

/** Formats integer minor units in the given currency. */
fun formatMinor(minor: Long, currency: String): String = MoneyFormat.formatMinor(minor, currency)

fun formatMinorInput(minor: Long): String =
    BigDecimal.valueOf(minor).movePointLeft(2).toPlainString().replace('.', ',')

fun recipientProviderLabel(isTbank: Boolean): String = if (isTbank) "Т-Банк" else "СБП"

fun recipientBankName(recipientBankName: String, isTbank: Boolean): String =
    recipientBankName.trim().ifEmpty { recipientProviderLabel(isTbank) }

fun attemptStatusLabel(status: PaymentAttemptStatus): String = when (status) {
    PaymentAttemptStatus.EXECUTING -> "Выполняется"
    PaymentAttemptStatus.AWAITING_CONFIRMATION -> "Ожидает подтверждения"
    PaymentAttemptStatus.COMPLETED -> "Выполнено"
    PaymentAttemptStatus.UNKNOWN -> "Статус неизвестен"
    PaymentAttemptStatus.FAILED -> "Отклонено"
}

fun attemptStatusDescription(status: PaymentAttemptStatus): String = when (status) {
    PaymentAttemptStatus.EXECUTING ->
        "Операция выполняется. Проверьте статус позже."

    PaymentAttemptStatus.AWAITING_CONFIRMATION ->
        "Банк ожидает подтверждения операции."

    PaymentAttemptStatus.COMPLETED ->
        "Перевод выполнен. Деньги отправлены получателю."

    PaymentAttemptStatus.UNKNOWN ->
        "Не удалось получить результат операции. Деньги могли быть отправлены."

    PaymentAttemptStatus.FAILED ->
        "Банк отклонил перевод. Деньги не отправлены."
}

/** Computed amounts shown on the confirmation, code and result screens. */
data class TransferSummary(
    val recipientLabel: String,
    val recipientPhone: String,
    val provider: String,
    val sourceAccountName: String,
    val amountMinor: Long,
    val commissionMinor: Long,
    val totalMinor: Long,
    val currency: String,
)
