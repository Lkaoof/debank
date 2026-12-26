package dev.debank.app.data

import com.google.common.truth.Truth.assertThat
import dev.debank.core.model.Account
import dev.debank.core.model.Card
import dev.debank.core.model.Category
import dev.debank.core.model.Currency
import dev.debank.core.model.Money
import dev.debank.core.model.Operation
import java.math.BigDecimal
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

class MappersTest {

    @Test
    fun `money converts to minor units with half up rounding`() {
        assertThat(Money(BigDecimal("12.34"), "RUB").toMinor()).isEqualTo(1234L)
        assertThat(Money(BigDecimal("100"), "RUB").toMinor()).isEqualTo(10_000L)
        assertThat(Money(BigDecimal("12.345"), "RUB").toMinor()).isEqualTo(1235L)
        assertThat(Money(BigDecimal("0.005"), "RUB").toMinor()).isEqualTo(1L)
        assertThat(Money(BigDecimal("0.004"), "RUB").toMinor()).isEqualTo(0L)
        assertThat((null as Money?).toMinor()).isNull()
        assertThat(BigDecimal("1e30").toMinorUnits()).isEqualTo(Long.MAX_VALUE)
        assertThat(BigDecimal("-1e30").toMinorUnits()).isEqualTo(Long.MIN_VALUE)
    }

    @Test
    fun `card numbers are masked to last four digits`() {
        assertThat(maskCardNumber("5536 9138 1234 5678")).isEqualTo("**** 5678")
        assertThat(maskCardNumber("1234")).isEqualTo("**** 1234")
        assertThat(maskCardNumber("**** 9876")).isEqualTo("**** 9876")
        assertThat(maskCardNumber("12")).isEqualTo("****")
        assertThat(maskCardNumber("")).isEmpty()
        assertThat(maskCardNumber("5536-9138-1234-5678")).doesNotContain("5536")
    }

    @Test
    fun `account maps money and currency to entity and view`() {
        val account = Account(
            id = "acc-1",
            name = "Дебетовая",
            accountType = "Current",
            status = "Active",
            currency = Currency(name = "RUB"),
            moneyAmount = Money(BigDecimal("1234.56"), "RUB"),
            creditLimit = Money(BigDecimal("10000"), "RUB"),
            debtAmount = Money(BigDecimal("0.50"), "RUB"),
        )

        val entity = account.toEntity(sortOrder = 2, updatedAt = 777L)

        assertThat(entity.id).isEqualTo("acc-1")
        assertThat(entity.name).isEqualTo("Дебетовая")
        assertThat(entity.accountType).isEqualTo("Current")
        assertThat(entity.status).isEqualTo("Active")
        assertThat(entity.currency).isEqualTo("RUB")
        assertThat(entity.balanceMinor).isEqualTo(123_456L)
        assertThat(entity.creditLimitMinor).isEqualTo(1_000_000L)
        assertThat(entity.debtMinor).isEqualTo(50L)
        assertThat(entity.sortOrder).isEqualTo(2)
        assertThat(entity.updatedAt).isEqualTo(777L)
        assertThat(entity.toView()).isEqualTo(
            AccountView(
                id = "acc-1",
                name = "Дебетовая",
                accountType = "Current",
                status = "Active",
                currency = "RUB",
                balanceMinor = 123_456L,
                creditLimitMinor = 1_000_000L,
                debtMinor = 50L,
                updatedAt = 777L,
            ),
        )
    }

    @Test
    fun `account defaults currency and keeps null money`() {
        val entity = Account(id = "acc-2").toEntity(sortOrder = 0, updatedAt = 1L)

        assertThat(entity.currency).isEqualTo("RUB")
        assertThat(entity.balanceMinor).isNull()
        assertThat(entity.creditLimitMinor).isNull()
        assertThat(entity.debtMinor).isNull()
    }

    @Test
    fun `card maps masked number and card key fallbacks`() {
        val card = Card(
            id = "card-id",
            ucid = "ucid-1",
            name = "Black",
            status = "Active",
            paymentSystem = "MIR",
            cardNumber = "5536 9138 1234 5678",
            isVirtual = true,
        )

        val entity = card.toEntity(accountId = "acc-1", index = 0, sortOrder = 3, updatedAt = 99L)

        assertThat(entity.cardKey).isEqualTo("ucid-1")
        assertThat(entity.accountId).isEqualTo("acc-1")
        assertThat(entity.id).isEqualTo("card-id")
        assertThat(entity.ucid).isEqualTo("ucid-1")
        assertThat(entity.name).isEqualTo("Black")
        assertThat(entity.maskedNumber).isEqualTo("**** 5678")
        assertThat(entity.status).isEqualTo("Active")
        assertThat(entity.paymentSystem).isEqualTo("MIR")
        assertThat(entity.isVirtual).isTrue()
        assertThat(entity.sortOrder).isEqualTo(3)
        assertThat(entity.updatedAt).isEqualTo(99L)
        assertThat(entity.toView()).isEqualTo(
            CardView(
                cardKey = "ucid-1",
                accountId = "acc-1",
                id = "card-id",
                name = "Black",
                maskedNumber = "**** 5678",
                status = "Active",
                paymentSystem = "MIR",
                isVirtual = true,
            ),
        )

        val byId = Card(id = "only-id", cardNumber = "1234")
            .toEntity(accountId = "acc-2", index = 0, sortOrder = 0, updatedAt = 1L)
        assertThat(byId.cardKey).isEqualTo("only-id")

        val fallback = Card(cardNumber = "1234")
            .toEntity(accountId = "acc-2", index = 2, sortOrder = 0, updatedAt = 1L)
        assertThat(fallback.cardKey).isEqualTo("acc-2#2")
    }

    @Test
    fun `operation extracts raw fields and stores positive amount`() {
        val raw = buildJsonObject {
            put("id", "op-1")
            put("mcc", "5411")
            put("merchant", buildJsonObject { put("name", "Пятёрочка") })
            put("cardNumber", "5536 9138 1234 5678")
            put("hasShoppingReceipt", true)
        }
        val operation = Operation(
            id = "op-1",
            account = "acc-1",
            type = "Debit",
            status = "OK",
            amount = Money(BigDecimal("-150.25"), "RUB"),
            description = "Покупка",
            operationTime = 1000L,
            debitingTime = 900L,
            category = Category(id = "c1", name = "Супермаркеты"),
            raw = raw,
        )

        val entity = operation.toEntity(updatedAt = 555L)

        assertThat(entity.id).isEqualTo("op-1")
        assertThat(entity.accountId).isEqualTo("acc-1")
        assertThat(entity.type).isEqualTo("Debit")
        assertThat(entity.status).isEqualTo("OK")
        assertThat(entity.amountMinor).isEqualTo(15_025L)
        assertThat(entity.currency).isEqualTo("RUB")
        assertThat(entity.description).isEqualTo("Покупка")
        assertThat(entity.categoryName).isEqualTo("Супермаркеты")
        assertThat(entity.merchant).isEqualTo("Пятёрочка")
        assertThat(entity.mcc).isEqualTo("5411")
        assertThat(entity.cardMasked).isEqualTo("**** 5678")
        assertThat(entity.operationTimeMs).isEqualTo(1000L)
        assertThat(entity.debitingTimeMs).isEqualTo(900L)
        assertThat(entity.effectiveTimeMs).isEqualTo(1000L)
        assertThat(entity.isTransfer).isFalse()
        assertThat(entity.hasReceipt).isTrue()
        assertThat(entity.rawJson).doesNotContain("5536")
        assertThat(entity.rawJson).contains("**** 5678")
        assertThat(entity.updatedAt).isEqualTo(555L)

        val view = entity.toView()
        assertThat(view.isDebit).isTrue()
        assertThat(view.timeMs).isEqualTo(1000L)
        assertThat(view).isEqualTo(
            OperationView(
                id = "op-1",
                accountId = "acc-1",
                type = "Debit",
                status = "OK",
                amountMinor = 15_025L,
                currency = "RUB",
                description = "Покупка",
                categoryName = "Супермаркеты",
                merchant = "Пятёрочка",
                mcc = "5411",
                cardMasked = "**** 5678",
                operationTimeMs = 1000L,
                debitingTimeMs = 900L,
                hasReceipt = true,
                rawJson = entity.rawJson,
            ),
        )
    }

    @Test
    fun `operation handles snake case raw fields and missing values`() {
        val raw = buildJsonObject {
            put("merchant", "Coffee")
            put("card_number", "**** 9876")
            put("has_shopping_receipt", "true")
        }
        val operation = Operation(
            id = "op-2",
            account = "acc-2",
            type = "Credit",
            amount = Money(BigDecimal("7"), ""),
            debitingTime = 2000L,
            raw = raw,
        )

        val entity = operation.toEntity(updatedAt = 1L)

        assertThat(entity.currency).isEqualTo("RUB")
        assertThat(entity.amountMinor).isEqualTo(700L)
        assertThat(entity.merchant).isEqualTo("Coffee")
        assertThat(entity.cardMasked).isEqualTo("**** 9876")
        assertThat(entity.hasReceipt).isTrue()
        assertThat(entity.mcc).isEmpty()
        assertThat(entity.categoryName).isEmpty()
        assertThat(entity.effectiveTimeMs).isEqualTo(2000L)
        assertThat(entity.toView().timeMs).isEqualTo(2000L)
        assertThat(entity.toView().isDebit).isFalse()

        val empty = Operation(
            id = "op-3",
            amount = Money(BigDecimal("1"), "USD"),
        ).toEntity(updatedAt = 2L)

        assertThat(empty.merchant).isEmpty()
        assertThat(empty.cardMasked).isEmpty()
        assertThat(empty.mcc).isEmpty()
        assertThat(empty.hasReceipt).isFalse()
        assertThat(empty.currency).isEqualTo("USD")
        assertThat(empty.amountMinor).isEqualTo(100L)
        assertThat(empty.operationTimeMs).isNull()
        assertThat(empty.effectiveTimeMs).isNull()
        assertThat(empty.toView().timeMs).isNull()
    }

    @Test
    fun `transfer flag is stored at mapping time`() {
        val transfer = Operation(
            id = "op-4",
            account = "acc-1",
            type = "Debit",
            description = "Оплата",
            category = Category(id = "c", name = "Покупки"),
            raw = buildJsonObject { put("workflowType", "TinkoffInner") },
        ).toEntity(updatedAt = 1L)
        assertThat(transfer.isTransfer).isTrue()

        val label = Operation(
            id = "op-5",
            account = "acc-1",
            type = "Debit",
            description = "Исходящий перевод",
        ).toEntity(updatedAt = 1L)
        assertThat(label.isTransfer).isTrue()

        val incoming = Operation(
            id = "op-6",
            account = "acc-1",
            type = "Credit",
            description = "Перевод",
        ).toEntity(updatedAt = 1L)
        assertThat(incoming.isTransfer).isFalse()
    }
}
