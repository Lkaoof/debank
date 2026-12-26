package dev.debank.app.data

import dev.debank.app.data.db.AccountEntity
import dev.debank.app.data.db.CardEntity
import dev.debank.app.data.db.OperationEntity
import dev.debank.app.data.db.OperationListRow
import dev.debank.core.model.Account
import dev.debank.core.model.Card
import dev.debank.core.model.Money
import dev.debank.core.model.Operation
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun Money?.toMinor(): Long? = this?.value?.toMinorUnits()

fun BigDecimal.toMinorUnits(): Long {
    val scaled = movePointRight(2).setScale(0, RoundingMode.HALF_UP)
    return try {
        scaled.longValueExact()
    } catch (_: ArithmeticException) {
        if (scaled.signum() >= 0) Long.MAX_VALUE else Long.MIN_VALUE
    }
}

fun maskCardNumber(number: String): String {
    val digits = number.filter { it.isDigit() }
    return when {
        digits.length >= 4 -> "**** " + digits.takeLast(4)
        number.isBlank() -> ""
        else -> "****"
    }
}

fun cardKeyFor(accountId: String, card: Card, index: Int): String =
    card.ucid?.takeIf { it.isNotBlank() }
        ?: card.id.takeIf { it.isNotBlank() }
        ?: "$accountId#$index"

fun Account.toEntity(sortOrder: Int, updatedAt: Long): AccountEntity = AccountEntity(
    id = id,
    name = name,
    accountType = accountType,
    status = status,
    currency = currency?.name?.ifEmpty { "RUB" } ?: "RUB",
    balanceMinor = moneyAmount.toMinor(),
    creditLimitMinor = creditLimit.toMinor(),
    debtMinor = debtAmount.toMinor(),
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun Card.toEntity(
    accountId: String,
    index: Int,
    sortOrder: Int,
    updatedAt: Long,
): CardEntity = CardEntity(
    cardKey = cardKeyFor(accountId, this, index),
    accountId = accountId,
    id = id,
    ucid = ucid,
    name = name,
    maskedNumber = maskCardNumber(cardNumber),
    status = status,
    paymentSystem = paymentSystem,
    isVirtual = isVirtual,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun Operation.toEntity(updatedAt: Long): OperationEntity {
    val rawObject = raw
    val cardNumber = rawObject.textAt("cardNumber") ?: rawObject.textAt("card_number") ?: ""
    val hasReceipt = rawObject.boolAt("hasShoppingReceipt")
        ?: rawObject.boolAt("has_shopping_receipt")
        ?: false
    val categoryName = category?.name ?: ""
    val merchant = rawObject.merchantName()
    val rawJson = sanitizeRaw(rawObject).toString()
    return OperationEntity(
        id = id,
        accountId = account,
        type = type,
        status = status,
        amountMinor = amount.value.abs().toMinorUnits(),
        currency = amount.currency.ifEmpty { "RUB" },
        description = description,
        categoryName = categoryName,
        merchant = merchant,
        mcc = rawObject.textAt("mcc") ?: "",
        cardMasked = maskCardNumber(cardNumber),
        operationTimeMs = operationTime,
        debitingTimeMs = debitingTime,
        effectiveTimeMs = operationTime ?: debitingTime,
        hasReceipt = hasReceipt,
        isTransfer = isTransferFields(
            type = type,
            description = description,
            categoryName = categoryName,
            merchant = merchant,
            rawJson = rawJson,
        ),
        rawJson = rawJson,
        updatedAt = updatedAt,
    )
}

/** Best-effort transfer selector matching the Payments tab's historical heuristic. */
internal fun isTransferFields(
    type: String,
    description: String,
    categoryName: String,
    merchant: String,
    rawJson: String,
): Boolean {
    if (type != "Debit") return false
    val text = listOf(description, categoryName, merchant)
        .joinToString(" ")
        .lowercase(java.util.Locale.ROOT)
    if (listOf("перевод", "сбп", "p2p").any { text.contains(it) }) return true
    val raw = rawJson.lowercase(java.util.Locale.ROOT)
    return listOf(
        "\"workflowtype\"",
        "\"pointertype\"",
        "\"p2p-anybank\"",
        "\"tinkoffinner\"",
    ).any { raw.contains(it) }
}

private val CARD_FIELD = Regex("(?i)(card.*number|card_number|pan)")
private val SECRET_FIELD = Regex("(?i)(cvv|cvc|pin|password|secret|token|cookie)")

/** Never persist full card numbers or credential-like values from the raw response. */
internal fun sanitizeRaw(obj: JsonObject): JsonObject = JsonObject(
    obj.mapValues { (key, value) -> sanitizeValue(key, value) },
)

private fun sanitizeValue(key: String, value: JsonElement): JsonElement = when {
    value is JsonNull -> value
    CARD_FIELD.matches(key) -> {
        val text = (value as? JsonPrimitive)?.content
        JsonPrimitive(if (text == null) "***" else maskCardNumber(text).ifEmpty { "***" })
    }
    SECRET_FIELD.matches(key) -> JsonPrimitive("***")
    value is JsonObject -> sanitizeRaw(value)
    value is JsonArray -> JsonArray(value.map { item ->
        if (item is JsonObject) sanitizeRaw(item) else item
    })
    else -> value
}

fun AccountEntity.toView(): AccountView = AccountView(
    id = id,
    name = name,
    accountType = accountType,
    status = status,
    currency = currency,
    balanceMinor = balanceMinor,
    creditLimitMinor = creditLimitMinor,
    debtMinor = debtMinor,
    updatedAt = updatedAt,
)

fun CardEntity.toView(): CardView = CardView(
    cardKey = cardKey,
    accountId = accountId,
    id = id,
    name = name,
    maskedNumber = maskedNumber,
    status = status,
    paymentSystem = paymentSystem,
    isVirtual = isVirtual,
)

fun OperationEntity.toView(): OperationView = OperationView(
    id = id,
    accountId = accountId,
    type = type,
    status = status,
    amountMinor = amountMinor,
    currency = currency,
    description = description,
    categoryName = categoryName,
    merchant = merchant,
    mcc = mcc,
    cardMasked = cardMasked,
    operationTimeMs = operationTimeMs,
    debitingTimeMs = debitingTimeMs,
    hasReceipt = hasReceipt,
    rawJson = rawJson,
)

fun OperationListRow.toView(): OperationView = OperationView(
    id = id,
    accountId = accountId,
    type = type,
    status = status,
    amountMinor = amountMinor,
    currency = currency,
    description = description,
    categoryName = categoryName,
    merchant = merchant,
    mcc = mcc,
    cardMasked = cardMasked,
    operationTimeMs = operationTimeMs,
    debitingTimeMs = debitingTimeMs,
    hasReceipt = hasReceipt,
    rawJson = "",
)

private fun JsonObject.textAt(key: String): String? = this[key].textOrNull()

private fun JsonElement?.textOrNull(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> content
    else -> null
}

private fun JsonObject.boolAt(key: String): Boolean? {
    val value = this[key]
    if (value == null || value is JsonNull || value !is JsonPrimitive) return null
    return when (value.content.trim().lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

private fun JsonObject.merchantName(): String {
    val value = this["merchant"] ?: return ""
    return when (value) {
        is JsonNull -> ""
        is JsonPrimitive -> value.content
        is JsonObject -> value.textAt("name") ?: ""
        else -> ""
    }
}
