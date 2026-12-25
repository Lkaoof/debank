package dev.debank.app.data.payments

import dev.debank.core.client.TBankClient
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.PaymentResult
import dev.debank.core.model.PreparedPayment
import dev.debank.core.model.Provider
import dev.debank.core.model.QrResolution
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer

/** Thin seam over the core payment API so the journal state machine is testable offline. */
interface PaymentGateway {
    suspend fun resolvePhone(phone: String): List<Recipient>
    suspend fun resolveQr(qr: String): QrResolution
    suspend fun prepareTransfer(order: SbpTransfer): PreparedPayment
    suspend fun prepareOrder(order: PaymentOrder): PreparedPayment
    suspend fun execute(prepared: PreparedPayment, idempotencyKey: String): PaymentResult
    suspend fun confirm(pending: AwaitingConfirmation, code: String): PaymentResult
    fun newIdempotencyKey(): String
    suspend fun receiptPdf(paymentId: String): ByteArray
}

class CorePaymentGateway(private val client: TBankClient) : PaymentGateway {
    override suspend fun resolvePhone(phone: String): List<Recipient> =
        client.payments.resolveRecipient(phone)

    override suspend fun resolveQr(qr: String): QrResolution =
        client.payments.providers.resolveQr(qr)

    override suspend fun prepareTransfer(order: SbpTransfer): PreparedPayment =
        prepareOrder(order)

    override suspend fun prepareOrder(order: PaymentOrder): PreparedPayment =
        client.payments.prepare(order)

    override suspend fun execute(prepared: PreparedPayment, idempotencyKey: String): PaymentResult =
        client.payments.execute(prepared, idempotencyKey)

    override suspend fun confirm(pending: AwaitingConfirmation, code: String): PaymentResult =
        client.payments.confirm(pending, code)

    override fun newIdempotencyKey(): String = client.payments.newIdempotencyKey()

    override suspend fun receiptPdf(paymentId: String): ByteArray =
        client.documents.receiptPdf(paymentId)
}
