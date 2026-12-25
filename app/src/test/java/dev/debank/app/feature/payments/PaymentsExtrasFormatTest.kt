package dev.debank.app.feature.payments

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.OperationView
import dev.debank.core.model.AccountStatement
import org.junit.Test

class PaymentsExtrasFormatTest {
    private fun operation(
        description: String = "",
        category: String = "",
        merchant: String = "",
        raw: String = "{}",
        debit: Boolean = true,
    ) = OperationView(
        id = "op-1",
        accountId = "acc-1",
        type = if (debit) "Debit" else "Credit",
        status = "COMPLETED",
        amountMinor = 100_00L,
        currency = "RUB",
        description = description,
        categoryName = category,
        merchant = merchant,
        mcc = "",
        cardMasked = "",
        operationTimeMs = 1_767_225_600_000L,
        debitingTimeMs = null,
        hasReceipt = false,
        rawJson = raw,
    )

    @Test
    fun `detects outgoing transfer operations by label or raw markers`() {
        assertThat(isTransferOperation(operation(description = "Исходящий перевод"))).isTrue()
        assertThat(isTransferOperation(operation(category = "Переводы"))).isTrue()
        assertThat(isTransferOperation(operation(description = "СБП перевод"))).isTrue()
        assertThat(isTransferOperation(operation(raw = """{"workflowType":"TinkoffInner"}"""))).isTrue()
        assertThat(isTransferOperation(operation(description = "Оплата в магазине"))).isFalse()
        assertThat(
            isTransferOperation(operation(description = "Перевод", debit = false)),
        ).isFalse()
    }

    @Test
    fun `formats statement period and status labels`() {
        val statement = AccountStatement(
            periodStartMs = 1_793_491_200_000L,
            periodEndMs = 1_796_083_200_000L,
            status = "READY",
        )
        assertThat(statementPeriodLabel(statement)).isEqualTo("01 ноября 2026 — 01 декабря 2026")
        assertThat(statementPeriodLabel(AccountStatement())).isEmpty()
        assertThat(statementStatusLabel("READY")).isEqualTo("Готова")
        assertThat(statementStatusLabel("PENDING")).isEqualTo("Формируется")
        assertThat(statementStatusLabel("")).isEmpty()
    }

    @Test
    fun `extracts operation payment id from raw payment block`() {
        assertThat(
            operationPaymentId(operation(raw = """{"payment":{"paymentId":"pay-1"}}""")),
        ).isEqualTo("pay-1")
        assertThat(
            operationPaymentId(operation(raw = """{"payment":{"paymentId":"  pay-1  "}}""")),
        ).isEqualTo("pay-1")
        assertThat(operationPaymentId(operation())).isEmpty()
        assertThat(operationPaymentId(operation(raw = """{"payment":null}"""))).isEmpty()
        assertThat(operationPaymentId(operation(raw = """{"payment":{"paymentId":null}}"""))).isEmpty()
        assertThat(operationPaymentId(operation(raw = "not-json"))).isEmpty()
    }

    @Test
    fun `pdf cache key is stable and filesystem safe`() {
        val first = pdfCacheKey("Statement", "acc/1", "st 2")
        val second = pdfCacheKey("Statement", "acc/1", "st 2")
        assertThat(first).isEqualTo(second)
        assertThat(first).matches("^[a-z0-9_-]{1,80}$")
        assertThat(pdfCacheKey("Statement", "acc/1", "st 3")).isNotEqualTo(first)
    }

    @Test
    fun `formats bank document status labels`() {
        assertThat(bankDocumentStatusLabel("READY")).isEqualTo("Готова")
        assertThat(bankDocumentStatusLabel("IN_PROGRESS")).isEqualTo("Формируется")
        assertThat(bankDocumentStatusLabel("ERROR")).isEqualTo("Ошибка")
        assertThat(bankDocumentStatusLabel("")).isEmpty()
    }
}
