package dev.debank.app.feature.home

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountView
import dev.debank.app.data.AccountWithCards
import org.junit.Test

class HomeFocusTest {
    @Test
    fun `filterHiddenAccounts drops hidden accounts and keeps order`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val c = account("acc-c")
        val hidden = setOf(AccountOrderKey.of("acc-b"))

        val result = filterHiddenAccounts(listOf(a, b, c), hidden)

        assertThat(result).containsExactly(a, c).inOrder()
    }

    @Test
    fun `filterHiddenAccounts with empty hidden keys returns same list`() {
        val accounts = listOf(account("acc-a"), account("acc-b"))

        val result = filterHiddenAccounts(accounts, emptySet())

        assertThat(result).isSameInstanceAs(accounts)
    }

    @Test
    fun `filterHiddenAccounts can hide every account`() {
        val accounts = listOf(account("acc-a"), account("acc-b"))
        val hidden = accounts.map { AccountOrderKey.of(it.account.id) }.toSet()

        assertThat(filterHiddenAccounts(accounts, hidden)).isEmpty()
    }

    @Test
    fun `applyAccountOrder followed by filtering keeps visible manual order`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val c = account("acc-c")
        val order = listOf(
            AccountOrderKey.of("acc-c"),
            AccountOrderKey.of("acc-b"),
            AccountOrderKey.of("acc-a"),
        )
        val hidden = setOf(AccountOrderKey.of("acc-b"))

        val ordered = applyAccountOrder(listOf(a, b, c), order)
        val visible = filterHiddenAccounts(ordered, hidden)

        assertThat(visible).containsExactly(c, a).inOrder()
    }

    @Test
    fun `resolveFocusAccount returns null for total and matches key`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val visible = listOf(a, b)

        assertThat(resolveFocusAccount(visible, AccountOrderKey.FOCUS_TOTAL)).isNull()
        assertThat(resolveFocusAccount(visible, AccountOrderKey.of("acc-b")))
            .isEqualTo(b)
        assertThat(resolveFocusAccount(visible, AccountOrderKey.of("acc-missing")))
            .isNull()
        assertThat(resolveFocusAccount(emptyList(), AccountOrderKey.of("acc-a")))
            .isNull()
    }

    @Test
    fun `resolveEffectiveFocusKey keeps visible focus and falls back to total`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val keyA = AccountOrderKey.of("acc-a")
        val keyB = AccountOrderKey.of("acc-b")

        assertThat(
            resolveEffectiveFocusKey(listOf(a, b), emptySet(), AccountOrderKey.FOCUS_TOTAL),
        ).isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(resolveEffectiveFocusKey(listOf(a, b), emptySet(), keyA))
            .isEqualTo(keyA)
        assertThat(
            resolveEffectiveFocusKey(listOf(a, b), setOf(keyB), keyB),
        ).isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(
            resolveEffectiveFocusKey(listOf(a), emptySet(), AccountOrderKey.of("acc-missing")),
        ).isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(resolveEffectiveFocusKey(emptyList(), emptySet(), keyA))
            .isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(resolveEffectiveFocusKey(listOf(a), emptySet(), "not-a-key"))
            .isEqualTo(AccountOrderKey.FOCUS_TOTAL)
    }

    private fun account(id: String): AccountWithCards = AccountWithCards(
        account = AccountView(
            id = id,
            name = "Account $id",
            accountType = "Current",
            status = "Active",
            currency = "RUB",
            balanceMinor = 10_000L,
            creditLimitMinor = null,
            debtMinor = null,
            updatedAt = 1L,
        ),
        cards = emptyList(),
    )
}
