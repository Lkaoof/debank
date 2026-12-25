package dev.debank.app.feature.home

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.AccountView
import dev.debank.app.data.AccountWithCards
import org.junit.Test

class HomeFormatTest {
    @Test
    fun `maps account types to russian labels`() {
        assertThat(accountTypeLabel("Current")).isEqualTo("Текущий")
        assertThat(accountTypeLabel("Credit")).isEqualTo("Кредитный")
        assertThat(accountTypeLabel("Saving")).isEqualTo("Накопительный")
        assertThat(accountTypeLabel("Deposit")).isEqualTo("Вклад")
        assertThat(accountTypeLabel("ExternalAccount")).isEqualTo("Внешний")
        assertThat(accountTypeLabel("SomethingNew")).isEqualTo("SomethingNew")
        assertThat(accountTypeLabel("")).isEqualTo("Счёт")
    }

    @Test
    fun `hides blank or active account status`() {
        assertThat(accountStatusLabel("")).isNull()
        assertThat(accountStatusLabel("Active")).isNull()
        assertThat(accountStatusLabel("ACTIVE")).isNull()
        assertThat(accountStatusLabel("Blocked")).isEqualTo("Blocked")
    }

    @Test
    fun `detects credit accounts`() {
        assertThat(isCreditAccount("Credit")).isTrue()
        assertThat(isCreditAccount("credit")).isTrue()
        assertThat(isCreditAccount("Current")).isFalse()
    }

    @Test
    fun `sums balances by currency skipping nulls and puts rub first`() {
        val accounts = listOf(
            account("1", "Current", "RUB", 10_000L),
            account("2", "Current", "USD", 500L),
            account("3", "Credit", "RUB", 20_000L),
            account("4", "Current", "RUB", null),
        )
        val totals = totalByCurrency(accounts)
        assertThat(totals).containsExactly(
            CurrencyTotal("RUB", 30_000L),
            CurrencyTotal("USD", 500L),
        ).inOrder()
    }

    @Test
    fun `returns empty totals for no accounts`() {
        assertThat(totalByCurrency(emptyList())).isEmpty()
    }

    private fun account(
        id: String,
        type: String,
        currency: String,
        balanceMinor: Long?,
    ): AccountWithCards = AccountWithCards(
        account = AccountView(
            id = id,
            name = "Account $id",
            accountType = type,
            status = "Active",
            currency = currency,
            balanceMinor = balanceMinor,
            creditLimitMinor = null,
            debtMinor = null,
            updatedAt = 1L,
        ),
        cards = emptyList(),
    )
}
