package dev.debank.core.model

import dev.debank.core.protocol.Formats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

/** An account a phone number can receive transfers to. */
data class Recipient(
    val phone: String = "",
    val maskedName: String = "",
    val bankName: String = "",
    val bankId: String = "",
    val bankMemberId: String? = null,
    val pointerLinkId: String = "",
    val workflowType: String = "",
    val isDefaultBank: Boolean = false,
    val isTbank: Boolean = false,
)

/** A field a payment to a provider takes, from the provider schema. */
data class ProviderField(
    val id: String = "",
    val name: String = "",
    val regexp: String = "",
    val hint: String = "",
    val type: String = "",
    val required: Boolean = false,
    val editable: Boolean = true,
    val order: Int = 0,
    val defaultValue: String = "",
    val visible: Boolean = true,
)

/** A payment provider, such as a utility or mobile operator. */
data class Provider(
    val id: String = "",
    val name: String = "",
    val fields: List<JsonObject> = emptyList(),
    val raw: JsonObject = JsonObject(emptyMap()),
)

/** Result of `qr/resolve`: candidate providers and the optional amount embedded in the QR. */
data class QrResolution(
    val providers: List<Provider> = emptyList(),
    val amount: Money? = null,
)

/** An account a payment can be charged to. */
data class SourceAccount(
    val id: String,
    val name: String,
    val balance: BigDecimal,
    val isCredit: Boolean,
)

/** Commission and limits quoted for a payment. */
data class Commission(
    val value: Money? = null,
    val total: Money? = null,
    val minAmount: BigDecimal? = null,
    val maxAmount: BigDecimal? = null,
    val description: String = "",
    val unfinishedFlag: Boolean = false,
    val raw: JsonObject = JsonObject(emptyMap()),
)

enum class Nds(val code: String) {
    INCLUDED("323"),
    EXEMPT("322"),
}

/** A transfer by phone number, inside T-Bank or via SBP. */
data class SbpTransfer(
    val phone: String,
    val amount: BigDecimal,
    val message: String = "",
    val recipient: Recipient? = null,
    val sourceAccount: String? = null,
) : PaymentOrder() {
    init {
        Formats.normalizePhone(phone)
        Formats.normalizeAmount(amount)
    }
}

/** A transfer by bank requisites, e.g. to a company. */
data class LegalTransfer(
    val amount: BigDecimal,
    val requisites: Map<String, String>,
    val fromQr: Boolean = false,
    val sourceAccount: String? = null,
) : PaymentOrder() {
    init {
        Formats.normalizeAmount(amount)
    }
}

/** A payment to a provider from the catalogue. */
data class BillPayment(
    val providerId: String,
    val fields: Map<String, String>,
    val amount: BigDecimal,
    val group: String = "",
    val sourceAccount: String? = null,
) : PaymentOrder() {
    init {
        Formats.normalizeAmount(amount)
    }
}

sealed class PaymentOrder

/** A validated payment ready for `PaymentsApi.execute`. */
data class PreparedPayment(
    val order: PaymentOrder,
    val sourceAccount: String,
    val payParameters: Map<String, Any?>,
    val commission: Commission,
    val recipient: Recipient? = null,
    val provider: Provider? = null,
)

/** A payment the bank accepted. */
data class PaymentCompleted(
    val paymentId: String,
    val idempotencyKey: String,
    val amount: Money? = null,
    val commission: Money? = null,
    val debited: Money? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
) : PaymentResult()

/** A payment waiting for a one-time code; pass it to `PaymentsApi.confirm`. */
data class AwaitingConfirmation(
    val idempotencyKey: String,
    val ticket: String,
    val initialOperation: String,
    val confirmationType: String,
    val codeLength: Int,
    val paymentId: String,
) : PaymentResult()

sealed class PaymentResult

fun parseProvider(obj: JsonObject): Provider {
    val fields: List<JsonObject> = when (val element: JsonElement? = obj["fields"]) {
        is JsonArray -> element.objects()
        is JsonObject -> listOf(element)
        else -> emptyList()
    }
    return Provider(
        id = obj.str("id") ?: "",
        name = obj.str("name") ?: "",
        fields = fields,
        raw = obj,
    )
}

fun parseCommission(obj: JsonObject): Commission = Commission(
    value = parseMoneyOrNull(obj["value"]),
    total = parseMoneyOrNull(obj["total"]),
    minAmount = (obj["minAmount"] ?: obj["min_amount"])?.decimalOrNull(),
    maxAmount = (obj["maxAmount"] ?: obj["max_amount"])?.decimalOrNull(),
    description = obj.str("description") ?: "",
    unfinishedFlag = obj["unfinishedFlag"]?.boolOrNull()
        ?: obj["unfinished_flag"]?.boolOrNull()
        ?: false,
    raw = obj,
)
