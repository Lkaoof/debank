package dev.debank.app.feature.home

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountView
import dev.debank.app.data.AccountWithCards
import org.junit.Test

class HomeAccountOrderTest {
    @Test
    fun `empty order keeps accounts unchanged in server order`() {
        val accounts = listOf(account("acc-a"), account("acc-b"), account("acc-c"))

        val result = applyAccountOrder(accounts, emptyList())

        assertThat(result).isSameInstanceAs(accounts)
        assertThat(result.map { it.account.id }).containsExactly("acc-a", "acc-b", "acc-c").inOrder()
    }

    @Test
    fun `known keys reorder accounts`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val c = account("acc-c")
        val order = listOf(
            AccountOrderKey.of("acc-c"),
            AccountOrderKey.of("acc-a"),
        )

        val result = applyAccountOrder(listOf(a, b, c), order)

        assertThat(result).containsExactly(c, a, b).inOrder()
    }

    @Test
    fun `unknown keys are ignored`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val order = listOf(
            "0000000000000000",
            AccountOrderKey.of("acc-b"),
            "ffffffffffffffff",
            AccountOrderKey.of("acc-a"),
        )

        val result = applyAccountOrder(listOf(a, b), order)

        assertThat(result).containsExactly(b, a).inOrder()
    }

    @Test
    fun `new accounts not in order are appended in server order`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val c = account("acc-c")
        val d = account("acc-d")
        val order = listOf(
            AccountOrderKey.of("acc-c"),
            AccountOrderKey.of("acc-b"),
        )

        val result = applyAccountOrder(listOf(a, b, c, d), order)
        assertThat(result).containsExactly(c, b, a, d).inOrder()
    }

    @Test
    fun `duplicate keys do not duplicate or drop accounts`() {
        val a = account("acc-a")
        val b = account("acc-b")
        val c = account("acc-c")
        val keyB = AccountOrderKey.of("acc-b")
        val keyA = AccountOrderKey.of("acc-a")
        val order = listOf(keyB, keyA, keyB, keyA)

        val result = applyAccountOrder(listOf(a, b, c), order)

        assertThat(result).containsExactly(b, a, c).inOrder()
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
