package dev.debank.cli

import dev.debank.core.api.LEGAL_PROVIDER
import dev.debank.core.api.SBP_PROVIDER
import dev.debank.core.client.TBankClient
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.PaymentOutcomeUnknownException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.TBankException
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.BillPayment
import dev.debank.core.model.Commission
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.PaymentCompleted
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.PaymentResult
import dev.debank.core.model.PreparedPayment
import dev.debank.core.model.SbpTransfer
import dev.debank.core.transport.Redact
import java.math.BigDecimal
import java.time.Instant

/** Shared prepare-summary-gate-execute-confirm flow for all payment commands. */
class PaymentRunner(
    private val client: TBankClient,
    private val attempts: AttemptsStore,
    private val io: ConsoleIO,
) {
    suspend fun run(prepared: PreparedPayment, key: String, summary: AttemptSummary, yes: Boolean): Int {
        for (line in Format.summaryLines(summary, key)) println(line)
        if (!yes) {
            println("Not confirmed: re-run with --yes to execute (idempotency key: $key).")
            return 0
        }
        val attempt = Attempt(
            key = key,
            createdAt = Instant.now().toString(),
            status = "pending",
            summary = summary,
            payParameters = mapToJsonObject(prepared.payParameters),
        )
        // Persist BEFORE execute so an outcome-unknown payment can be retried with the same key.
        attempts.put(attempt)
        return executePrepared(prepared, attempt)
    }

    suspend fun retry(key: String, yes: Boolean): Int {
        val attempt = attempts.get(key)
            ?: throw CliException("no stored payment attempt for key '$key'", 1)
        for (line in Format.summaryLines(attempt.summary, key)) println(line)
        println("  Stored status: ${attempt.status}")
        if (!yes) {
            println("Not confirmed: re-run with --yes to resend the same payment (idempotency key: $key).")
            return 0
        }
        val params = jsonToAny(attempt.payParameters) as? Map<*, *>
            ?: throw CliException("stored attempt '$key' has invalid payParameters", 1)
        val payParameters = LinkedHashMap<String, Any?>()
        for ((name, value) in params) {
            payParameters[name.toString()] = value
        }
        val provider = payParameters["provider"] as? String ?: ""
        // PaymentsApi.execute only reads prepared.payParameters; the order is a placeholder.
        val placeholderOrder = BillPayment(
            providerId = provider,
            fields = emptyMap(),
            amount = BigDecimal.ONE,
            sourceAccount = attempt.summary.sourceAccount,
        )
        val prepared = PreparedPayment(
            order = placeholderOrder,
            sourceAccount = attempt.summary.sourceAccount,
            payParameters = payParameters,
            commission = Commission(),
        )
        return executePrepared(prepared, attempt)
    }

    private suspend fun executePrepared(prepared: PreparedPayment, attempt: Attempt): Int {
        val key = attempt.key
        val result = try {
            client.payments.execute(prepared, key)
        } catch (e: PaymentOutcomeUnknownException) {
            attempts.put(attempt.copy(status = "unknown"))
            printOutcomeUnknown(key, e)
            return 1
        } catch (e: TBankException) {
            attempts.put(attempt.copy(status = "failed"))
            throw e
        }
        return handleResult(result, attempt)
    }

    private suspend fun handleResult(result: PaymentResult, attempt: Attempt): Int = when (result) {
        is PaymentCompleted -> {
            attempts.put(attempt.copy(status = "completed", paymentId = result.paymentId, pending = null))
            printCompleted(result)
            0
        }
        is AwaitingConfirmation -> confirmLoop(result, attempt)
    }

    private suspend fun confirmLoop(initial: AwaitingConfirmation, attempt: Attempt): Int {
        var pending = initial
        var current = attempt.copy(status = "awaiting_confirmation", pending = pendingInfo(initial))
        attempts.put(current)
        val maxAttempts = 3
        for (attemptNumber in 1..maxAttempts) {
            val hint = if (pending.codeLength > 0) " (${pending.codeLength} digits)" else ""
            val code = io.readSecret("Confirmation code$hint [attempt $attemptNumber/$maxAttempts]: ").trim()
            if (code.isEmpty()) {
                println("Empty code; try again.")
                continue
            }
            val result = try {
                client.payments.confirm(pending, code)
            } catch (e: PaymentOutcomeUnknownException) {
                attempts.put(current.copy(status = "unknown"))
                printOutcomeUnknown(pending.idempotencyKey, e)
                return 1
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: NotAuthenticatedException) {
                throw e
            } catch (e: TBankException) {
                println("Code rejected: ${Redact.redact(readableError(e))}")
                continue
            }
            when (result) {
                is PaymentCompleted -> {
                    attempts.put(current.copy(status = "completed", paymentId = result.paymentId, pending = null))
                    printCompleted(result)
                    return 0
                }
                is AwaitingConfirmation -> {
                    pending = result
                    current = current.copy(pending = pendingInfo(result))
                    attempts.put(current)
                    println("Confirmation still pending; enter the code again.")
                }
            }
        }
        println("Payment not confirmed after $maxAttempts attempts.")
        println("  Idempotency key: ${pending.idempotencyKey}")
        println("  Retry the same payment with: debank pay-retry --key ${pending.idempotencyKey} --yes")
        return 1
    }

    private fun pendingInfo(pending: AwaitingConfirmation): PendingInfo = PendingInfo(
        ticket = pending.ticket,
        initialOperation = pending.initialOperation,
        confirmationType = pending.confirmationType,
        codeLength = pending.codeLength,
        paymentId = pending.paymentId,
    )

    private fun printCompleted(result: PaymentCompleted) {
        println("Payment completed.")
        println("  paymentId: ${result.paymentId.ifEmpty { "(not returned)" }}")
        println("  idempotency key: ${result.idempotencyKey}")
        result.amount?.let { println("  amount: ${Format.money(it.value, it.currency)}") }
        result.commission?.let { println("  commission: ${Format.money(it.value, it.currency)}") }
        result.debited?.let { println("  debited: ${Format.money(it.value, it.currency)}") }
    }

    private fun printOutcomeUnknown(key: String, error: PaymentOutcomeUnknownException) {
        println("Payment outcome unknown: ${Redact.redact(readableError(error))}")
        println("Idempotency key: $key")
        println("The payment may or may not have been executed. Do not create a new payment.")
        println("Retry the same request with the same key:")
        println("  debank pay-retry --key $key --yes")
    }
}

fun buildAttemptSummary(order: PaymentOrder, prepared: PreparedPayment, recipientLabel: String): AttemptSummary {
    val amount = when (order) {
        is SbpTransfer -> order.amount
        is LegalTransfer -> order.amount
        is BillPayment -> order.amount
    }
    val provider = when (order) {
        is SbpTransfer -> SBP_PROVIDER
        is LegalTransfer -> LEGAL_PROVIDER
        is BillPayment -> order.providerId
    }
    val kind = when (order) {
        is SbpTransfer -> "phone"
        is LegalTransfer -> "legal"
        is BillPayment -> "bill"
    }
    val commissionValue = prepared.commission.value?.value ?: BigDecimal.ZERO
    val total = prepared.commission.total?.value ?: amount.add(commissionValue)
    return AttemptSummary(
        kind = kind,
        recipient = recipientLabel,
        sourceAccount = prepared.sourceAccount,
        amount = Format.money(amount),
        commission = Format.money(commissionValue),
        total = Format.money(total),
        provider = provider,
    )
}
