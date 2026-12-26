package dev.debank.app.data.payments

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "payment_attempts")
data class PaymentAttemptEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    val status: String,
    @ColumnInfo(name = "recipient_label") val recipientLabel: String,
    @ColumnInfo(name = "recipient_phone") val recipientPhone: String,
    val provider: String,
    @ColumnInfo(name = "source_account_id") val sourceAccountId: String,
    @ColumnInfo(name = "source_account_name") val sourceAccountName: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "commission_minor") val commissionMinor: Long,
    @ColumnInfo(name = "total_minor") val totalMinor: Long,
    val currency: String,
    @ColumnInfo(name = "pay_parameters_json") val payParametersJson: String,
    @ColumnInfo(name = "payment_id") val paymentId: String,
    @ColumnInfo(name = "pending_ticket") val pendingTicket: String,
    @ColumnInfo(name = "pending_initial_operation") val pendingInitialOperation: String,
    @ColumnInfo(name = "pending_confirmation_type") val pendingConfirmationType: String,
    @ColumnInfo(name = "pending_code_length") val pendingCodeLength: Int,
    @ColumnInfo(name = "confirm_attempts_used") val confirmAttemptsUsed: Int,
    @ColumnInfo(name = "last_error") val lastError: String,
    @ColumnInfo(name = "kind", defaultValue = "'transfer'") val kind: String = "transfer",
)
