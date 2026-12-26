package dev.debank.app.data.payments

import dev.debank.app.data.toMinorUnits
import dev.debank.app.util.ErrorMessages
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.PaymentOutcomeUnknownException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.TBankException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.BillPayment
import dev.debank.core.model.Commission
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.PaymentCompleted
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.PreparedPayment
import dev.debank.core.model.Provider
import dev.debank.core.model.QrResolution
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer
import dev.debank.core.protocol.Formats
import dev.debank.core.transport.Redact
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The persisted payment state machine (ADR-009). It is the only Android code that
 * calls `/v1/pay`: an attempt's idempotency key and frozen payParameters are saved
 * before execution and only ever reused, never regenerated, on reconciliation.
 */
class PaymentJournal(
    private val store: PaymentAttemptStore,
    private val gateway: PaymentGateway,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()

    val attempts: Flow<List<PaymentAttempt>> = store.observeAll()

    suspend fun resolveRecipients(phone: String): List<Recipient> = gateway.resolvePhone(phone)

    suspend fun resolveQr(qr: String): QrResolution = gateway.resolveQr(qr)

    suspend fun prepareTransfer(
        phone: String,
        recipient: Recipient,
        amount: BigDecimal,
        sourceAccountId: String,
        sourceAccountName: String,
        message: String = "",
    ): TransferQuote {
        if (amount.signum() <= 0) {
            throw ValidationException("INVALID_AMOUNT", "amount must be positive")
        }
        val amountValue = Formats.normalizeAmount(amount)
        val orderPhone = Formats.normalizePhone(recipient.phone.ifBlank { phone })
        val order = SbpTransfer(
            phone = orderPhone,
            amount = amountValue,
            message = message,
            recipient = recipient,
            sourceAccount = sourceAccountId,
        )
        val prepared = gateway.prepareTransfer(order)
        val provider = prepared.payParameters["provider"] as? String ?: ""
        val commissionValue = prepared.commission.value?.value ?: BigDecimal.ZERO
        val totalValue = prepared.commission.total?.value ?: amountValue.add(commissionValue)
        val recipientLabel = recipient.maskedName.ifBlank { "Получатель" } +
            " · " +
            recipient.bankName.ifBlank { if (recipient.isTbank) "Т-Банк" else "СБП" }
        val currency = prepared.commission.value?.currency?.ifBlank { "RUB" }
            ?: prepared.commission.total?.currency?.ifBlank { "RUB" }
            ?: "RUB"
        return TransferQuote(
            recipientLabel = recipientLabel,
            recipientPhone = orderPhone,
            provider = provider,
            sourceAccountId = sourceAccountId,
            sourceAccountName = sourceAccountName,
            amountMinor = amountValue.toMinorUnits(),
            commissionMinor = commissionValue.toMinorUnits(),
            totalMinor = totalValue.toMinorUnits(),
            currency = currency,
            prepared = prepared,
        )
    }

    suspend fun prepareQr(
        order: PaymentOrder,
        label: String,
        sourceAccountId: String,
        sourceAccountName: String,
    ): TransferQuote {
        val rawAmount = orderAmount(order)
        if (rawAmount.signum() <= 0) {
            throw ValidationException("INVALID_AMOUNT", "amount must be positive")
        }
        val orderAmount = Formats.normalizeAmount(rawAmount)
        val prepared = gateway.prepareOrder(order)
        val provider = prepared.payParameters["provider"] as? String ?: ""
        val commissionValue = prepared.commission.value?.value ?: BigDecimal.ZERO
        val totalValue = prepared.commission.total?.value ?: orderAmount.add(commissionValue)
        val currency = prepared.commission.value?.currency?.ifBlank { "RUB" }
            ?: prepared.commission.total?.currency?.ifBlank { "RUB" }
            ?: "RUB"
        return TransferQuote(
            recipientLabel = label,
            recipientPhone = "",
            provider = provider,
            sourceAccountId = sourceAccountId,
            sourceAccountName = sourceAccountName,
            amountMinor = orderAmount.toMinorUnits(),
            commissionMinor = commissionValue.toMinorUnits(),
            totalMinor = totalValue.toMinorUnits(),
            currency = currency,
            prepared = prepared,
        )
    }

    suspend fun executeTransfer(
        quote: TransferQuote,
        kind: PaymentAttemptKind = PaymentAttemptKind.TRANSFER,
    ): PaymentAttempt = mutex.withLock {
        val prepared = quote.prepared
        val order = prepared.order
        val phone = (order as? SbpTransfer)?.let { Formats.normalizePhone(it.phone) } ?: ""
        val amount = Formats.normalizeAmount(orderAmount(order))
        val commission = prepared.commission.value?.value ?: BigDecimal.ZERO
        val total = prepared.commission.total?.value ?: amount.add(commission)
        val key = allocateKey()
        val now = clock()
        val attempt = PaymentAttempt(
            key = key,
            createdAtMs = now,
            updatedAtMs = now,
            status = PaymentAttemptStatus.EXECUTING,
            recipientLabel = quote.recipientLabel,
            recipientPhone = quote.recipientPhone.ifBlank { phone },
            provider = prepared.payParameters["provider"] as? String ?: "",
            sourceAccountId = quote.sourceAccountId,
            sourceAccountName = quote.sourceAccountName,
            amountMinor = amount.toMinorUnits(),
            commissionMinor = commission.toMinorUnits(),
            totalMinor = total.toMinorUnits(),
            currency = quote.currency,
            payParametersJson = mapToJsonObject(prepared.payParameters).toString(),
            kind = kind,
        )
        // Persist BEFORE the HTTP call so a kill mid-flight leaves a reconcilable key.
        store.save(attempt)
        val result = try {
            gateway.execute(rebuildPrepared(attempt), key)
        } catch (_: PaymentOutcomeUnknownException) {
            return@withLock persistUnknown(attempt)
        } catch (e: SessionExpiredException) {
            persistUnknown(attempt, safeErrorMessage(e))
            throw e
        } catch (e: NotAuthenticatedException) {
            persistUnknown(attempt, safeErrorMessage(e))
            throw e
        } catch (e: TBankException) {
            val failed = attempt.copy(
                updatedAtMs = clock(),
                status = PaymentAttemptStatus.FAILED,
                lastError = safeErrorMessage(e),
            )
            persistSafely(failed)
            return@withLock failed
        } catch (e: CancellationException) {
            withContext(NonCancellable) { persistUnknown(attempt) }
            throw e
        } catch (_: Throwable) {
            // Anything unexpected after persistence leaves the outcome uncertain; never
            // return to the confirmation screen where a new idempotency key could be minted.
            return@withLock persistUnknown(attempt)
        }
        val updated = when (result) {
            is PaymentCompleted -> attempt.completed(result.paymentId)
            is AwaitingConfirmation -> attempt.awaiting(result)
        }
        persistSafely(updated)
        updated
    }

    suspend fun confirmCode(key: String, code: String): PaymentAttempt = mutex.withLock {
        val attempt = loadAttempt(key)
        if (attempt.status != PaymentAttemptStatus.AWAITING_CONFIRMATION ||
            attempt.confirmAttemptsUsed >= MAX_CONFIRM_ATTEMPTS
        ) {
            return@withLock attempt
        }
        val pending = AwaitingConfirmation(
            idempotencyKey = attempt.key,
            ticket = attempt.pendingTicket,
            initialOperation = attempt.pendingInitialOperation,
            confirmationType = attempt.pendingConfirmationType,
            codeLength = attempt.pendingCodeLength,
            paymentId = attempt.paymentId,
        )
        val result = try {
            gateway.confirm(pending, code)
        } catch (_: PaymentOutcomeUnknownException) {
            val updated = attempt.copy(
                updatedAtMs = clock(),
                status = PaymentAttemptStatus.UNKNOWN,
                lastError = UNKNOWN_OUTCOME_MESSAGE,
            )
            persistSafely(updated)
            return@withLock updated
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: NotAuthenticatedException) {
            throw e
        } catch (e: TBankException) {
            val terminal = isTerminalConfirmationError(e)
            val updated = if (terminal) {
                attempt.copy(
                    updatedAtMs = clock(),
                    status = PaymentAttemptStatus.FAILED,
                    pendingTicket = "",
                    pendingInitialOperation = "",
                    pendingConfirmationType = "",
                    pendingCodeLength = 0,
                    confirmAttemptsUsed = 0,
                    lastError = safeErrorMessage(e),
                )
            } else {
                attempt.copy(
                    updatedAtMs = clock(),
                    confirmAttemptsUsed = attempt.confirmAttemptsUsed + 1,
                    lastError = safeErrorMessage(e),
                )
            }
            persistSafely(updated)
            return@withLock updated
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            val updated = attempt.copy(
                updatedAtMs = clock(),
                status = PaymentAttemptStatus.UNKNOWN,
                lastError = UNKNOWN_OUTCOME_MESSAGE,
            )
            persistSafely(updated)
            return@withLock updated
        }
        val updated = when (result) {
            is PaymentCompleted -> attempt.completed(result.paymentId)
            is AwaitingConfirmation -> attempt.awaiting(result)
        }
        persistSafely(updated)
        updated
    }

    /**
     * Reconcile an uncertain attempt by re-sending the exact saved payParameters
     * with the SAME idempotency key. The only retry path; never allocates a key.
     */
    suspend fun verifyStatus(key: String): PaymentAttempt = mutex.withLock {
        val attempt = loadAttempt(key)
        val allowed = when (attempt.status) {
            PaymentAttemptStatus.EXECUTING, PaymentAttemptStatus.UNKNOWN -> true
            PaymentAttemptStatus.AWAITING_CONFIRMATION ->
                attempt.confirmAttemptsUsed >= MAX_CONFIRM_ATTEMPTS
            PaymentAttemptStatus.COMPLETED, PaymentAttemptStatus.FAILED -> false
        }
        if (!allowed) return@withLock attempt
        val result = try {
            gateway.execute(rebuildPrepared(attempt), attempt.key)
        } catch (_: PaymentOutcomeUnknownException) {
            val updated = attempt.copy(
                updatedAtMs = clock(),
                status = PaymentAttemptStatus.UNKNOWN,
                lastError = UNKNOWN_OUTCOME_MESSAGE,
            )
            persistSafely(updated)
            return@withLock updated
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: NotAuthenticatedException) {
            throw e
        } catch (e: TBankException) {
            val terminal = attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION &&
                isTerminalConfirmationError(e)
            val updated = if (terminal) {
                attempt.copy(
                    updatedAtMs = clock(),
                    status = PaymentAttemptStatus.FAILED,
                    pendingTicket = "",
                    pendingInitialOperation = "",
                    pendingConfirmationType = "",
                    pendingCodeLength = 0,
                    confirmAttemptsUsed = 0,
                    lastError = safeErrorMessage(e),
                )
            } else {
                val status = if (attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION) {
                    PaymentAttemptStatus.AWAITING_CONFIRMATION
                } else {
                    PaymentAttemptStatus.UNKNOWN
                }
                attempt.copy(
                    updatedAtMs = clock(),
                    status = status,
                    lastError = safeErrorMessage(e),
                )
            }
            persistSafely(updated)
            return@withLock updated
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            val updated = attempt.copy(
                updatedAtMs = clock(),
                status = PaymentAttemptStatus.UNKNOWN,
                lastError = UNKNOWN_OUTCOME_MESSAGE,
            )
            persistSafely(updated)
            return@withLock updated
        }
        val updated = when (result) {
            is PaymentCompleted -> attempt.completed(result.paymentId)
            is AwaitingConfirmation -> attempt.awaiting(result)
        }
        persistSafely(updated)
        updated
    }

    suspend fun get(key: String): PaymentAttempt? = store.get(key)

    /** Most recently updated attempt, used to recover UI state if a save/call raced. */
    suspend fun latestAttempt(): PaymentAttempt? =
        store.observeAll().first().maxByOrNull { it.updatedAtMs }

    private suspend fun allocateKey(): String {
        val persistedMax = store.observeAll().first()
            .mapNotNull { it.key.toLongOrNull() }
            .maxOrNull() ?: 0L
        val proposed = gateway.newIdempotencyKey()
        val proposedNumber = proposed.toLongOrNull()
        if (proposedNumber == null && persistedMax == 0L && store.get(proposed) == null) {
            return proposed
        }
        var candidate = maxOf(proposedNumber ?: 0L, persistedMax + 1L, clock())
        while (store.get(candidate.toString()) != null) candidate++
        return candidate.toString()
    }

    private suspend fun persistUnknown(
        attempt: PaymentAttempt,
        message: String = UNKNOWN_OUTCOME_MESSAGE,
    ): PaymentAttempt {
        val updated = attempt.copy(
            updatedAtMs = clock(),
            status = PaymentAttemptStatus.UNKNOWN,
            lastError = message,
        )
        persistSafely(updated)
        return updated
    }

    /**
     * Best-effort persistence after an HTTP call. A storage failure must not throw
     * the caller back to a screen where a fresh idempotency key could be generated.
     */
    private suspend fun persistSafely(attempt: PaymentAttempt) {
        try {
            store.save(attempt)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                try {
                    store.save(attempt)
                } catch (_: Throwable) {
                }
            }
            throw e
        } catch (_: Throwable) {
        }
    }

    private suspend fun loadAttempt(key: String): PaymentAttempt =
        store.get(key) ?: throw IllegalStateException("payment attempt not found")

    private fun PaymentAttempt.completed(paymentId: String): PaymentAttempt = copy(
        updatedAtMs = clock(),
        status = PaymentAttemptStatus.COMPLETED,
        paymentId = paymentId.ifBlank { this.paymentId },
        pendingTicket = "",
        pendingInitialOperation = "",
        pendingConfirmationType = "",
        pendingCodeLength = 0,
        confirmAttemptsUsed = 0,
        lastError = "",
    )

    private fun PaymentAttempt.awaiting(result: AwaitingConfirmation): PaymentAttempt {
        val sameStep = pendingTicket.isNotEmpty() &&
            pendingTicket == result.ticket &&
            pendingInitialOperation == result.initialOperation &&
            pendingConfirmationType == result.confirmationType
        return copy(
            updatedAtMs = clock(),
            status = PaymentAttemptStatus.AWAITING_CONFIRMATION,
            paymentId = result.paymentId.ifEmpty { paymentId },
            pendingTicket = result.ticket,
            pendingInitialOperation = result.initialOperation,
            pendingConfirmationType = result.confirmationType,
            pendingCodeLength = result.codeLength,
            confirmAttemptsUsed = if (sameStep) confirmAttemptsUsed else 0,
            lastError = "",
        )
    }

    private fun safeErrorMessage(error: Throwable): String =
        Redact.redact(ErrorMessages.userMessage(error))

    private fun isTerminalConfirmationError(error: TBankException): Boolean {
        val text = "${error.code} ${error.message.orEmpty()}".lowercase()
        if (TERMINAL_CONFIRMATION_CODES.any { it in text }) return true
        val ticketProblem = "ticket" in text &&
            listOf("expired", "invalid", "not_found", "not found", "cancel", "kill")
                .any { it in text }
        val operationProblem = ("operation" in text || "confirmation" in text) &&
            listOf("expired", "rejected", "cancel").any { it in text }
        return ticketProblem || operationProblem
    }

    private fun rebuildPrepared(attempt: PaymentAttempt): PreparedPayment {
        val payParameters = decodePayParameters(attempt.payParametersJson)
        val provider = payParameters["provider"] as? String ?: attempt.provider
        // PaymentsApi.execute only reads prepared.payParameters; order is a placeholder.
        val order = BillPayment(
            providerId = provider,
            fields = emptyMap(),
            amount = BigDecimal.ONE,
            sourceAccount = attempt.sourceAccountId,
        )
        return PreparedPayment(
            order = order,
            sourceAccount = attempt.sourceAccountId,
            payParameters = payParameters,
            commission = Commission(),
        )
    }

    companion object {
        const val MAX_CONFIRM_ATTEMPTS = 3

        const val UNKNOWN_OUTCOME_MESSAGE =
            "Статус платежа неизвестен. Проверьте операцию или повторите проверку с тем же ключом."

        private val TERMINAL_CONFIRMATION_CODES = listOf(
            "ticket_expired",
            "ticket_not_found",
            "ticket_invalid",
            "operation_expired",
            "operation_rejected",
            "confirmation_expired",
            "confirmation_cancelled",
            "confirmation_canceled",
            "confirmation_rejected",
        )
    }
}

private fun mapToJsonObject(map: Map<String, Any?>): JsonObject =
    anyToJson(map) as? JsonObject ?: JsonObject(emptyMap())

private fun orderAmount(order: PaymentOrder): BigDecimal = when (order) {
    is SbpTransfer -> order.amount
    is LegalTransfer -> order.amount
    is BillPayment -> order.amount
}

private fun anyToJson(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Map<*, *> -> buildJsonObject {
        for ((key, item) in value) {
            put(key.toString(), anyToJson(item))
        }
    }
    is Iterable<*> -> JsonArray(value.map(::anyToJson))
    is Array<*> -> JsonArray(value.map(::anyToJson))
    else -> JsonPrimitive(value.toString())
}

private fun decodePayParameters(json: String): LinkedHashMap<String, Any?> {
    val element = Json.parseToJsonElement(json)
    val obj = element as? JsonObject
        ?: throw IllegalStateException("stored payParameters is not a JSON object")
    val result = LinkedHashMap<String, Any?>()
    for ((key, value) in obj) {
        result[key] = jsonToAny(value)
    }
    return result
}

private fun jsonToAny(element: JsonElement): Any? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        element.isString -> element.content
        element.content == "true" -> true
        element.content == "false" -> false
        element.content.contains('.') ||
            element.content.contains('e') ||
            element.content.contains('E') ->
            element.content.toDoubleOrNull() ?: element.content

        else -> element.content.toLongOrNull() ?: element.content
    }
    is JsonObject -> {
        val out = LinkedHashMap<String, Any?>()
        for ((key, value) in element) {
            out[key] = jsonToAny(value)
        }
        out
    }
    is JsonArray -> element.map(::jsonToAny)
}
