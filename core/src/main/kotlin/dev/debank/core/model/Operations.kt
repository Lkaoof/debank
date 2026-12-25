package dev.debank.core.model

import kotlinx.serialization.json.JsonObject

/** Spending category assigned by the bank. */
data class Category(
    val id: String = "",
    val name: String = "",
    val raw: JsonObject = JsonObject(emptyMap()),
)

/** A single operation. [operationTime] and [debitingTime] are Unix epoch milliseconds. */
data class Operation(
    val id: String = "",
    val account: String = "",
    val type: String = "",
    val status: String = "",
    val amount: Money = Money(java.math.BigDecimal.ZERO),
    val description: String = "",
    val operationTime: Long? = null,
    val debitingTime: Long? = null,
    val category: Category? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
) {
    val isDebit: Boolean
        get() = type == "Debit"

    val time: Long?
        get() = operationTime ?: debitingTime
}

fun parseCategory(obj: JsonObject): Category = Category(
    id = obj.str("id") ?: "",
    name = obj.str("name") ?: "",
    raw = obj,
)

fun parseOperation(obj: JsonObject): Operation = Operation(
    id = obj.str("id") ?: "",
    account = obj.str("account", "accountId", "account_id") ?: "",
    type = obj.str("type") ?: "",
    status = obj.str("status") ?: "",
    amount = parseMoney(obj["amount"]),
    description = obj.str("description") ?: "",
    operationTime = parseBankTime(obj["operationTime"] ?: obj["operation_time"]),
    debitingTime = parseBankTime(obj["debitingTime"] ?: obj["debiting_time"]),
    category = (obj["category"] as? JsonObject)?.let(::parseCategory),
    raw = obj,
)
