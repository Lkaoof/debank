package dev.debank.cli

import com.google.common.truth.Truth.assertThat
import dev.debank.core.model.Money
import dev.debank.core.model.Operation
import dev.debank.core.model.Recipient
import org.junit.Test
import java.math.BigDecimal

class FormattingTest {
    @Test
    fun `money formats with two decimals`() {
        assertThat(Format.money(BigDecimal("100"))).isEqualTo("100.00 RUB")
        assertThat(Format.money(BigDecimal("12.345"), "RUB")).isEqualTo("12.35 RUB")
        assertThat(Format.money(BigDecimal("0.5"), "USD")).isEqualTo("0.50 USD")
    }

    @Test
    fun `card mask keeps last four digits`() {
        assertThat(Format.maskCard("5536 9138 1234 5678")).isEqualTo("**** 5678")
        assertThat(Format.maskCard("1234")).isEqualTo("**** 1234")
        assertThat(Format.maskCard("12")).isEqualTo("****")
        assertThat(Format.maskCard("")).isEqualTo("—")
    }

    @Test
    fun `operation amounts are signed by type`() {
        val debit = Operation(type = "Debit", amount = Money(BigDecimal("12.5"), "RUB"))
        val credit = Operation(type = "Credit", amount = Money(BigDecimal("7"), "RUB"))
        assertThat(Format.signedAmount(debit)).isEqualTo("-12.50 RUB")
        assertThat(Format.signedAmount(credit)).isEqualTo("+7.00 RUB")
    }

    @Test
    fun `recipient line shows flags and identifiers`() {
        val recipient = Recipient(
            phone = "+79990001122",
            maskedName = "Иван И.",
            bankName = "T-Bank",
            bankId = "bank-1",
            bankMemberId = "member-1",
            pointerLinkId = "pointer-1",
            workflowType = "TinkoffInner",
            isDefaultBank = true,
            isTbank = true,
        )
        val line = Format.recipientLine(0, recipient)
        assertThat(line).contains("[0]")
        assertThat(line).contains("bank=T-Bank (id=bank-1)")
        assertThat(line).contains("default=yes")
        assertThat(line).contains("type=T-Bank")
        assertThat(line).contains("name=Иван И.")
        assertThat(line).contains("workflowType=TinkoffInner")
        assertThat(line).contains("pointerLinkId=pointer-1")
        assertThat(line).contains("bankMemberId=member-1")
    }

    @Test
    fun `summary lines include all payment parts`() {
        val summary = AttemptSummary(
            kind = "phone",
            recipient = "Иван И. — T-Bank (+79990001122)",
            sourceAccount = "acc-1",
            amount = "10.00 RUB",
            commission = "0.50 RUB",
            total = "10.50 RUB",
            provider = "p2p-anybank",
        )
        val lines = Format.summaryLines(summary, "key-1")
        assertThat(lines).containsExactly(
            "Payment summary",
            "  Recipient: Иван И. — T-Bank (+79990001122)",
            "  Source account: acc-1",
            "  Amount: 10.00 RUB",
            "  Commission: 0.50 RUB",
            "  Total: 10.50 RUB",
            "  Idempotency key: key-1",
        ).inOrder()
    }

    @Test
    fun `unknown time and empty values render safely`() {
        assertThat(Format.formatTime(null)).isEqualTo("—")
        val line = Format.recipientLine(1, Recipient(phone = "+79990001122", bankName = "", isTbank = false))
        assertThat(line).contains("default=no")
        assertThat(line).contains("type=SBP")
        assertThat(line).contains("name=(hidden)")
        assertThat(line).contains("bankMemberId=—")
    }
}
