package dev.debank.app.data.payments

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PaymentAttemptMappingTest {

    private fun sampleAttempt(kind: PaymentAttemptKind) = PaymentAttempt(
        key = "key-1",
        createdAtMs = 1L,
        updatedAtMs = 2L,
        status = PaymentAttemptStatus.EXECUTING,
        recipientLabel = "Получатель",
        recipientPhone = "+79990001122",
        provider = "p2p-anybank",
        sourceAccountId = "acc-1",
        sourceAccountName = "Дебетовая",
        amountMinor = 10_000L,
        commissionMinor = 100L,
        totalMinor = 10_100L,
        currency = "RUB",
        payParametersJson = "{}",
        kind = kind,
    )

    @Test
    fun `transfer kind round-trips through entity`() {
        val entity = sampleAttempt(PaymentAttemptKind.TRANSFER).toPaymentAttemptEntity()
        assertThat(entity.kind).isEqualTo("transfer")
        assertThat(entity.toPaymentAttempt().kind).isEqualTo(PaymentAttemptKind.TRANSFER)
    }

    @Test
    fun `qr kind round-trips through entity`() {
        val entity = sampleAttempt(PaymentAttemptKind.QR).toPaymentAttemptEntity()
        assertThat(entity.kind).isEqualTo("qr")
        assertThat(entity.toPaymentAttempt().kind).isEqualTo(PaymentAttemptKind.QR)
    }

    @Test
    fun `legacy unknown kind wire falls back to transfer`() {
        val entity = sampleAttempt(PaymentAttemptKind.TRANSFER)
            .toPaymentAttemptEntity()
            .copy(kind = "  ")
        assertThat(entity.toPaymentAttempt().kind).isEqualTo(PaymentAttemptKind.TRANSFER)

        assertThat(PaymentAttemptKind.fromWire(" QR ")).isEqualTo(PaymentAttemptKind.QR)
        assertThat(PaymentAttemptKind.fromWire("transfer")).isEqualTo(PaymentAttemptKind.TRANSFER)
        assertThat(PaymentAttemptKind.fromWire("something")).isEqualTo(PaymentAttemptKind.TRANSFER)
    }

    @Test
    fun `copy preserves kind`() {
        val attempt = sampleAttempt(PaymentAttemptKind.QR)
        assertThat(attempt.copy(status = PaymentAttemptStatus.COMPLETED).kind)
            .isEqualTo(PaymentAttemptKind.QR)
    }
}
