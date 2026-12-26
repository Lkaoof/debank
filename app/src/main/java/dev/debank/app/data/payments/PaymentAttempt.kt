package dev.debank.app.data.payments

import androidx.compose.runtime.Immutable
import dev.debank.core.model.PreparedPayment

enum class PaymentAttemptStatus(val wire: String) {
    EXECUTING("executing"),
    AWAITING_CONFIRMATION("awaiting_confirmation"),
    COMPLETED("completed"),
    FAILED("failed"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(value: String): PaymentAttemptStatus =
            entries.firstOrNull { it.wire == value.trim().lowercase() } ?: UNKNOWN
    }
}

enum class PaymentAttemptKind(val wire: String) {
    TRANSFER("transfer"),
    QR("qr"),
    ;

    companion object {
        fun fromWire(value: String): PaymentAttemptKind =
            entries.firstOrNull { it.wire == value.trim().lowercase() } ?: TRANSFER
    }
}

/** A persisted money-moving attempt; its idempotency key never changes after creation. */
@Immutable
data class PaymentAttempt(
    val key: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val status: PaymentAttemptStatus,
    val recipientLabel: String,
    val recipientPhone: String,
    val provider: String,
    val sourceAccountId: String,
    val sourceAccountName: String,
    val amountMinor: Long,
    val commissionMinor: Long,
    val totalMinor: Long,
    val currency: String = "RUB",
    val payParametersJson: String,
    val paymentId: String = "",
    val pendingTicket: String = "",
    val pendingInitialOperation: String = "",
    val pendingConfirmationType: String = "",
    val pendingCodeLength: Int = 0,
    val confirmAttemptsUsed: Int = 0,
    val lastError: String = "",
    val kind: PaymentAttemptKind = PaymentAttemptKind.TRANSFER,
)

/** Confirmation-screen summary; [currency] defaults to RUB. */
data class TransferSummary(
    val recipientLabel: String,
    val recipientPhone: String,
    val provider: String,
    val sourceAccountId: String,
    val sourceAccountName: String,
    val amountMinor: Long,
    val commissionMinor: Long,
    val totalMinor: Long,
    val currency: String = "RUB",
)

/** Frozen quote: the UI confirms these exact numbers before [PaymentJournal.executeTransfer]. */
data class TransferQuote(
    val recipientLabel: String,
    val recipientPhone: String,
    val provider: String,
    val sourceAccountId: String,
    val sourceAccountName: String,
    val amountMinor: Long,
    val commissionMinor: Long,
    val totalMinor: Long,
    val currency: String = "RUB",
    val prepared: PreparedPayment,
) {
    val summary: TransferSummary
        get() = TransferSummary(
            recipientLabel = recipientLabel,
            recipientPhone = recipientPhone,
            provider = provider,
            sourceAccountId = sourceAccountId,
            sourceAccountName = sourceAccountName,
            amountMinor = amountMinor,
            commissionMinor = commissionMinor,
            totalMinor = totalMinor,
            currency = currency,
        )
}
