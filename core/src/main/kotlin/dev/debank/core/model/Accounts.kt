package dev.debank.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** A card attached to an account. */
data class Card(
    val id: String = "",
    val ucid: String? = null,
    val name: String = "",
    val status: String = "",
    val paymentSystem: String = "",
    val cardNumber: String = "",
    val isVirtual: Boolean = false,
    val raw: JsonObject = JsonObject(emptyMap()),
)

/** A bank account. Unknown fields stay available in [raw]. */
data class Account(
    val id: String = "",
    val name: String = "",
    val accountType: String = "",
    val status: String = "",
    val currency: Currency? = null,
    val moneyAmount: Money? = null,
    val creditLimit: Money? = null,
    val debtAmount: Money? = null,
    val cards: List<Card> = emptyList(),
    val card: Card? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
) {
    val allCards: List<Card>
        get() = cards.ifEmpty { listOfNotNull(card) }

    val isRub: Boolean
        get() {
            val name = (currency?.name ?: "RUB").uppercase()
            return name in RUB_NAMES
        }

    val balance: Money?
        get() = moneyAmount

    private companion object {
        val RUB_NAMES = setOf("RUB", "RUBLES", "РОССИЙСКИЙ РУБЛЬ", "₽")
    }
}

fun parseCard(obj: JsonObject): Card = Card(
    id = obj.str("id") ?: "",
    ucid = obj.str("ucid"),
    name = obj.str("name") ?: "",
    status = obj.str("status") ?: "",
    paymentSystem = obj.str("paymentSystem", "payment_system") ?: "",
    cardNumber = obj.str("cardNumber", "card_number") ?: "",
    isVirtual = obj["isVirtual"]?.boolOrNull() ?: obj["is_virtual"]?.boolOrNull() ?: false,
    raw = obj,
)

fun parseAccount(obj: JsonObject): Account {
    val cards: List<Card> = when (val element: JsonElement? = obj["cards"]) {
        is JsonArray -> element.objects().map(::parseCard)
        is JsonObject -> listOf(parseCard(element))
        else -> emptyList()
    }
    val card = (obj["card"] as? JsonObject)?.let(::parseCard)
    return Account(
        id = obj.str("id") ?: "",
        name = obj.str("name") ?: "",
        accountType = obj.str("accountType", "account_type") ?: "",
        status = obj.str("status") ?: "",
        currency = parseCurrency(obj["currency"]),
        moneyAmount = parseMoneyOrNull(obj["moneyAmount"] ?: obj["money_amount"]),
        creditLimit = parseMoneyOrNull(obj["creditLimit"] ?: obj["credit_limit"]),
        debtAmount = parseMoneyOrNull(obj["debtAmount"] ?: obj["debt_amount"]),
        cards = cards,
        card = card,
        raw = obj,
    )
}
