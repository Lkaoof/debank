package dev.debank.core.api

import dev.debank.core.errors.ConfirmationPendingException
import dev.debank.core.errors.PaymentOutcomeUnknownException
import dev.debank.core.errors.TransportException
import dev.debank.core.errors.UnreadableResponseException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.BillPayment
import dev.debank.core.model.Commission
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.PaymentCompleted
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.PaymentResult
import dev.debank.core.model.PreparedPayment
import dev.debank.core.model.Provider
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer
import dev.debank.core.model.parseCommission
import dev.debank.core.model.parseMoneyOrNull
import dev.debank.core.model.str
import dev.debank.core.protocol.Constants
import dev.debank.core.protocol.Credentials
import dev.debank.core.protocol.DeviceProfile
import dev.debank.core.protocol.Endpoints
import dev.debank.core.protocol.Envelope
import dev.debank.core.protocol.Formats
import dev.debank.core.protocol.HttpRequest
import dev.debank.core.protocol.PayProtocol
import dev.debank.core.protocol.PaymentQr
import dev.debank.core.protocol.QrProtocol
import dev.debank.core.transport.HttpResponse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

private val BIK_REGEX = Regex("^(?![0]{9})[012]\\d{8}$")

const val SBP_PROVIDER = "p2p-anybank"
const val LEGAL_PROVIDER = "transfer-legal"
const val LEGAL_GROUP = "Переводы"

class PaymentsApi(
    private val caller: ApiCaller,
    private val accounts: AccountsApi,
    private val device: DeviceProfile,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    qrResolveDiagnostics: (String) -> Unit = {},
) {
    val recipients: RecipientsApi = RecipientsApi(caller)
    val providers: ProvidersApi = ProvidersApi(caller, diagnostics = qrResolveDiagnostics)

    private var lastKey: Long = 0L

    @Synchronized
    fun newIdempotencyKey(): String {
        lastKey = maxOf(lastKey + 1, nowMs())
        return lastKey.toString()
    }

    suspend fun resolveRecipient(phone: String): List<Recipient> = recipients.resolve(phone)

    fun parseQr(qr: String): PaymentQr = QrProtocol.parsePaymentQr(qr)

    suspend fun prepare(order: PaymentOrder): PreparedPayment {
        val source = order.sourceAccount() ?: accounts.defaultSource()
        return when (order) {
            is SbpTransfer -> prepareSbp(order, source)
            is LegalTransfer -> prepareLegal(order, source)
            is BillPayment -> prepareBill(order, source)
        }
    }

    suspend fun execute(prepared: PreparedPayment, idempotencyKey: String): PaymentResult {
        val parameters = LinkedHashMap<String, Any?>(prepared.payParameters)
        parameters["userPaymentId"] = idempotencyKey
        return send(idempotencyKey) { creds ->
            PayProtocol.buildPayRequest(creds, device, parameters)
        }
    }

    suspend fun confirm(pending: AwaitingConfirmation, code: String): PaymentResult =
        send(pending.idempotencyKey) { creds ->
            PayProtocol.buildConfirmRequest(
                creds,
                device,
                pending.ticket,
                code,
                pending.initialOperation,
                pending.confirmationType,
            )
        }

    suspend fun commission(
        provider: String,
        paymentType: String,
        sourceAccount: String,
        amount: BigDecimal,
        providerFields: Map<String, String>,
    ): Commission {
        val parameters = linkedMapOf<String, Any?>(
            "account" to sourceAccount,
            "moneyAmount" to Formats.wireAmount(amount),
            "currency" to "RUB",
            "paymentType" to paymentType,
            "provider" to provider,
            "providerFields" to providerFields,
            "isTransferStatus" to "false",
            "isUrgentTransfer" to "false",
        )
        val body = linkedMapOf<String, Any?>("payParameters" to parameters)
        val data = caller.getJson(Endpoints.PAYMENT_COMMISSION, body = body)
        val commission = parseCommission(data as? JsonObject ?: JsonObject(emptyMap()))
        checkLimits(commission, amount)
        return commission
    }

    private suspend fun prepareSbp(order: SbpTransfer, source: String): PreparedPayment {
        val phone = Formats.normalizePhone(order.phone)
        val amount = Formats.normalizeAmount(order.amount)
        val recipient = order.recipient
            ?: RecipientsApi.pickRecipient(phone, recipients.resolve(phone))
        if (order.recipient != null && recipient.phone != phone) {
            throw ValidationException(
                "RECIPIENT_MISMATCH",
                "the chosen recipient was resolved for a different phone",
            )
        }
        val fields = linkedMapOf(
            "pointerType" to Constants.SBP_PHONE_POINTER_TYPE,
            "pointer" to phone,
            "maskedFIO" to recipient.maskedName,
            "pointerLinkId" to recipient.pointerLinkId,
        )
        if (!recipient.bankMemberId.isNullOrEmpty()) {
            fields["bankMemberId"] = recipient.bankMemberId
        }
        val commission = commission(
            provider = SBP_PROVIDER,
            paymentType = "Transfer",
            sourceAccount = source,
            amount = amount,
            providerFields = fields,
        )
        if (order.message.isNotEmpty()) {
            fields["message"] = order.message
        }
        return PreparedPayment(
            order = order,
            sourceAccount = source,
            payParameters = payParameters(SBP_PROVIDER, source, amount, fields, transfer = true),
            commission = commission,
            recipient = recipient,
        )
    }

    private suspend fun prepareLegal(order: LegalTransfer, source: String): PreparedPayment {
        val fields = linkedMapOf<String, String>()
        for ((key, raw) in order.requisites) {
            val value = raw.trim()
            if (value.isNotEmpty()) fields[key] = value
        }
        if (!fields.containsKey("nds")) fields["nds"] = "322"
        fillLegalBankFields(fields)
        val provider = validated(LEGAL_PROVIDER, LEGAL_GROUP, fields)
        val amount = Formats.normalizeAmount(order.amount)
        val commission = commission(
            provider = LEGAL_PROVIDER,
            paymentType = "Transfer",
            sourceAccount = source,
            amount = amount,
            providerFields = fields,
        )
        val parameters = payParameters(LEGAL_PROVIDER, source, amount, fields, transfer = true)
        if (order.fromQr) {
            parameters["paidByPhoto"] = "QR"
        }
        return PreparedPayment(
            order = order,
            sourceAccount = source,
            payParameters = parameters,
            commission = commission,
            provider = provider,
        )
    }

    private suspend fun fillLegalBankFields(fields: MutableMap<String, String>) {
        val wantsBankName = fields["bankName"].isNullOrBlank()
        val wantsCorrAcnt = fields["bankCorrAcnt"].isNullOrBlank()
        if (!wantsBankName && !wantsCorrAcnt) return
        val bik = fields["bankBik"]?.trim() ?: return
        if (!BIK_REGEX.matches(bik)) return
        val info = providers.bankByBik(bik)
        if (wantsBankName) {
            bankNameFrom(info)?.let { fields["bankName"] = it }
        }
        if (wantsCorrAcnt) {
            corrAccountFrom(info)?.let { fields["bankCorrAcnt"] = it }
        }
    }

    private fun bankNameFrom(info: JsonObject): String? = firstNonBlank(
        info.str("name"),
        info.str("bankName"),
    )

    private fun corrAccountFrom(info: JsonObject): String? = firstNonBlank(
        (info["correspondentAccount"] as? JsonObject)?.str("value"),
        info.str("correspondentAccount"),
        info.str("bankCorrAcnt"),
        info.str("corrAccount"),
    )

    private fun firstNonBlank(vararg values: String?): String? {
        for (value in values) {
            val trimmed = value?.trim()
            if (!trimmed.isNullOrEmpty()) return trimmed
        }
        return null
    }

    private suspend fun prepareBill(order: BillPayment, source: String): PreparedPayment {
        val fields = LinkedHashMap(order.fields)
        val provider = validated(order.providerId, order.group, fields)
        val amount = Formats.normalizeAmount(order.amount)
        val commission = commission(
            provider = order.providerId,
            paymentType = "Payment",
            sourceAccount = source,
            amount = amount,
            providerFields = fields,
        )
        return PreparedPayment(
            order = order,
            sourceAccount = source,
            payParameters = payParameters(order.providerId, source, amount, fields),
            commission = commission,
            provider = provider,
        )
    }

    private suspend fun validated(
        providerId: String,
        group: String,
        fields: Map<String, String>,
    ): Provider {
        val provider = providers.find(providerId, group = group)
        val problems = validateFields(provider, fields)
        if (problems.isNotEmpty()) {
            throw ProviderFieldsInvalidException(providerId, problems)
        }
        return provider
    }

    private suspend fun send(
        idempotencyKey: String,
        build: (Credentials) -> HttpRequest,
    ): PaymentResult {
        val response = try {
            caller.sendOnce(build)
        } catch (exc: TransportException) {
            throw PaymentOutcomeUnknownException(idempotencyKey, exc)
        }
        return result(response, idempotencyKey)
    }

    private fun result(response: HttpResponse, idempotencyKey: String): PaymentResult {
        if (response.status >= 500) {
            throw PaymentOutcomeUnknownException(
                idempotencyKey,
                TransportException("HTTP ${response.status}"),
            )
        }
        val payload: JsonElement = try {
            Envelope.unwrap(response.status, response.body)
        } catch (exc: ConfirmationPendingException) {
            val pending = exc.pending
            return AwaitingConfirmation(
                idempotencyKey = idempotencyKey,
                ticket = pending.ticket,
                initialOperation = pending.initialOperation,
                confirmationType = pending.confirmationType,
                codeLength = pending.codeLength,
                paymentId = pending.paymentId,
            )
        } catch (exc: UnreadableResponseException) {
            throw PaymentOutcomeUnknownException(idempotencyKey, exc)
        } catch (exc: TransportException) {
            throw PaymentOutcomeUnknownException(idempotencyKey, exc)
        }
        val obj = payload as? JsonObject ?: JsonObject(emptyMap())
        val info = obj["commissionInfo"] as? JsonObject ?: JsonObject(emptyMap())
        val paymentId = obj.str("paymentId")?.takeIf { it.isNotEmpty() }
            ?: obj.str("id")?.takeIf { it.isNotEmpty() }
            ?: ""
        return PaymentCompleted(
            paymentId = paymentId,
            idempotencyKey = idempotencyKey,
            amount = parseMoneyOrNull(info["amount"]),
            commission = parseMoneyOrNull(info["commission"]),
            debited = parseMoneyOrNull(info["amountWithCommission"]),
            raw = obj,
        )
    }
}

private fun PaymentOrder.sourceAccount(): String? = when (this) {
    is SbpTransfer -> sourceAccount
    is LegalTransfer -> sourceAccount
    is BillPayment -> sourceAccount
}

private fun checkLimits(commission: Commission, amount: BigDecimal) {
    val min = commission.minAmount
    if (min != null && amount < min) {
        throw InvalidAmountException("minimum amount for this payment is $min")
    }
    val max = commission.maxAmount
    if (max != null && amount > max) {
        throw InvalidAmountException("maximum amount for this payment is $max")
    }
}

private fun payParameters(
    provider: String,
    source: String,
    amount: BigDecimal,
    fields: Map<String, String>,
    transfer: Boolean = false,
): LinkedHashMap<String, Any?> {
    val parameters = linkedMapOf<String, Any?>(
        "provider" to provider,
        "currency" to "RUB",
        "account" to source,
        "moneyAmount" to Formats.wireAmount(amount),
        "providerFields" to fields,
    )
    if (transfer) {
        parameters["isTransferStatus"] = "false"
        parameters["isUrgentTransfer"] = "false"
    }
    parameters["cellularService"] = "WiFi"
    parameters["frontCamera"] = "true"
    return parameters
}
