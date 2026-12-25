package dev.debank.app.feature.payments

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.payments.PaymentAttemptStatus
import java.math.BigDecimal
import org.junit.Test

class TransferFormatTest {
    @Test
    fun `parses valid ruble amounts`() {
        assertThat(parseRubAmountInput("100")).isEqualTo(BigDecimal("100"))
        assertThat(parseRubAmountInput("100,50")).isEqualTo(BigDecimal("100.50"))
        assertThat(parseRubAmountInput("100.50")).isEqualTo(BigDecimal("100.50"))
        assertThat(parseRubAmountInput("  100,5  ")).isEqualTo(BigDecimal("100.5"))
        assertThat(parseRubAmountInput("1 000,50")).isEqualTo(BigDecimal("1000.50"))
        assertThat(parseRubAmountInput("1\u00A0000\u00A0000,99"))
            .isEqualTo(BigDecimal("1000000.99"))
        assertThat(parseRubAmountInput("0,01")).isEqualTo(BigDecimal("0.01"))
    }

    @Test
    fun `rejects invalid non-positive and over-precise amounts`() {
        assertThat(parseRubAmountInput("")).isNull()
        assertThat(parseRubAmountInput("   ")).isNull()
        assertThat(parseRubAmountInput("0")).isNull()
        assertThat(parseRubAmountInput("0,00")).isNull()
        assertThat(parseRubAmountInput("-100")).isNull()
        assertThat(parseRubAmountInput("100,123")).isNull()
        assertThat(parseRubAmountInput("100.123")).isNull()
        assertThat(parseRubAmountInput("100,00,00")).isNull()
        assertThat(parseRubAmountInput("1 000.50,25")).isNull()
        assertThat(parseRubAmountInput("abc")).isNull()
        assertThat(parseRubAmountInput("100abc")).isNull()
        assertThat(parseRubAmountInput(",50")).isNull()
        assertThat(parseRubAmountInput("50,")).isNull()
        assertThat(parseRubAmountInput("+100")).isNull()
    }

    @Test
    fun `formats minor units as rubles`() {
        assertThat(formatMinor(100_000L)).isEqualTo("1\u00A0000,00\u00A0₽")
        assertThat(formatMinor(0L)).isEqualTo("0,00\u00A0₽")
        assertThat(formatMinor(123_456L)).isEqualTo("1\u00A0234,56\u00A0₽")
        assertThat(formatMinor(50_000L, "USD")).isEqualTo("500,00\u00A0USD")
    }

    @Test
    fun `formats minor units back to editable input`() {
        assertThat(formatMinorInput(100_000L)).isEqualTo("1000,00")
        assertThat(formatMinorInput(12_345L)).isEqualTo("123,45")
        assertThat(formatMinorInput(5L)).isEqualTo("0,05")
    }

    @Test
    fun `labels recipient providers`() {
        assertThat(recipientProviderLabel(isTbank = true)).isEqualTo("Т-Банк")
        assertThat(recipientProviderLabel(isTbank = false)).isEqualTo("СБП")
        assertThat(recipientBankName("Сбербанк", false)).isEqualTo("Сбербанк")
        assertThat(recipientBankName("  ", true)).isEqualTo("Т-Банк")
        assertThat(recipientBankName("", false)).isEqualTo("СБП")
    }

    @Test
    fun `maps attempt statuses to russian labels and descriptions`() {
        assertThat(attemptStatusLabel(PaymentAttemptStatus.COMPLETED)).isEqualTo("Выполнено")
        assertThat(attemptStatusLabel(PaymentAttemptStatus.AWAITING_CONFIRMATION))
            .isEqualTo("Ожидает подтверждения")
        assertThat(attemptStatusLabel(PaymentAttemptStatus.UNKNOWN)).isEqualTo("Статус неизвестен")
        assertThat(attemptStatusLabel(PaymentAttemptStatus.FAILED)).isEqualTo("Отклонено")
        assertThat(attemptStatusLabel(PaymentAttemptStatus.EXECUTING)).isEqualTo("Выполняется")

        for (status in PaymentAttemptStatus.entries) {
            assertThat(attemptStatusDescription(status)).isNotEmpty()
        }
        assertThat(attemptStatusDescription(PaymentAttemptStatus.UNKNOWN))
            .contains("Деньги могли быть отправлены")
        assertThat(attemptStatusDescription(PaymentAttemptStatus.FAILED))
            .contains("не отправлены")
    }
}
