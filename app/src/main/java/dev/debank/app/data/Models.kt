package dev.debank.app.data

data class CardView(
    val cardKey: String,
    val accountId: String,
    val id: String,
    val name: String,
    val maskedNumber: String,
    val status: String,
    val paymentSystem: String,
    val isVirtual: Boolean,
)

data class AccountView(
    val id: String,
    val name: String,
    val accountType: String,
    val status: String,
    val currency: String,
    val balanceMinor: Long?,
    val creditLimitMinor: Long?,
    val debtMinor: Long?,
    val updatedAt: Long,
)

data class AccountWithCards(
    val account: AccountView,
    val cards: List<CardView>,
)

data class OperationView(
    val id: String,
    val accountId: String,
    val type: String,
    val status: String,
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val categoryName: String,
    val merchant: String,
    val mcc: String,
    val cardMasked: String,
    val operationTimeMs: Long?,
    val debitingTimeMs: Long?,
    val hasReceipt: Boolean,
    val rawJson: String,
) {
    val timeMs: Long?
        get() = operationTimeMs ?: debitingTimeMs

    val isDebit: Boolean
        get() = type == "Debit"
}
