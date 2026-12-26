package dev.debank.app.feature.payments

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.OperationView
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument
import org.junit.Test

class PaymentsTextFormatTest {
    @Test
    fun `friendly pdf name sanitizes title date and key`() {
        val dateMs = 1_767_225_600_000L // 01.01.2026 03:00 Europe/Moscow
        assertThat(friendlyPdfName("Справка о доходах / 2", dateMs, "ab12-cd34"))
            .isEqualTo("Справка_о_доходах_2_01-01-2026_ab12-cd34.pdf")
        assertThat(friendlyPdfName("  Выписка.pdf ", dateMs, "abcdef1234567890"))
            .isEqualTo("Выписка_01-01-2026_abcdef123456.pdf")
        assertThat(friendlyPdfName("", null, "")).isEqualTo("Документ.pdf")
        assertThat(friendlyPdfName("Отчёт: *?%", null, "!!"))
            .isEqualTo("Отчёт.pdf")
    }

    @Test
    fun `py pdf names contain only safe characters`() {
        val name = friendlyPdfName("Справка <script> 123", 1_767_225_600_000L, "a/b c")
        assertThat(Regex("[A-Za-zА-Яа-яЁё0-9_-]+\\.pdf").matches(name)).isTrue()
        assertThat(name).doesNotContain("<")
        assertThat(name).doesNotContain(" ")
        assertThat(name).doesNotContain("/")
    }

    @Test
    fun `short pdf key derives suffix from cache key`() {
        assertThat(shortPdfKey(pdfCacheKey("bankdoc", "doc-1"))).hasLength(8)
        assertThat(shortPdfKey("")).isEqualTo("pdf")
        assertThat(shortPdfKey("statement")).isEqualTo("statemen")
    }

    @Test
    fun `cache keys require identifiers`() {
        assertThat(bankDocumentCacheKey(BankDocument())).isEmpty()
        assertThat(bankDocumentCacheKey(BankDocument(id = "doc-1"))).startsWith("bankdoc-")
        assertThat(statementCacheKey(AccountStatement())).isEmpty()
        assertThat(statementCacheKey(AccountStatement(id = "s1"))).isEmpty()
        assertThat(statementCacheKey(AccountStatement(id = "s1", accountId = "a1")))
            .startsWith("statement-")
        val operation = OperationView(
            id = "op-1",
            accountId = "acc-1",
            type = "Debit",
            status = "COMPLETED",
            amountMinor = 100_00L,
            currency = "RUB",
            description = "",
            categoryName = "",
            merchant = "",
            mcc = "",
            cardMasked = "",
            operationTimeMs = null,
            debitingTimeMs = null,
            hasReceipt = true,
            rawJson = """{"payment":{"paymentId":"pay-1"}}""",
        )
        assertThat(operationReceiptCacheKey(operation)).startsWith("receipt-")
        assertThat(operationReceiptCacheKey(operation.copy(rawJson = "{}"))).isEmpty()
    }

    @Test
    fun `active attempt statuses exclude terminal states`() {
        assertThat(isActiveAttemptStatus(PaymentAttemptStatus.EXECUTING)).isTrue()
        assertThat(isActiveAttemptStatus(PaymentAttemptStatus.AWAITING_CONFIRMATION)).isTrue()
        assertThat(isActiveAttemptStatus(PaymentAttemptStatus.UNKNOWN)).isTrue()
        assertThat(isActiveAttemptStatus(PaymentAttemptStatus.COMPLETED)).isFalse()
        assertThat(isActiveAttemptStatus(PaymentAttemptStatus.FAILED)).isFalse()
    }
}
