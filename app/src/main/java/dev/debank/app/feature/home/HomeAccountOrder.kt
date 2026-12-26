package dev.debank.app.feature.home

import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountWithCards

/**
 * Applies the saved manual account order to the server-ordered accounts list.
 *
 * [orderKeys] contains opaque [AccountOrderKey] hashes only (never raw account
 * IDs). Behavior:
 * - empty order -> the input list is returned unchanged (server order);
 * - keys matching accounts move those accounts to the front in key order;
 * - unknown keys and duplicate keys are ignored (first occurrence wins);
 * - accounts not present in [orderKeys] are appended in server order.
 */
fun applyAccountOrder(
    accounts: List<AccountWithCards>,
    orderKeys: List<String>,
): List<AccountWithCards> {
    if (orderKeys.isEmpty() || accounts.size < 2) return accounts
    val rankByKey = HashMap<String, Int>(orderKeys.size)
    orderKeys.forEachIndexed { index, key ->
        if (!rankByKey.containsKey(key)) rankByKey[key] = index
    }
    return accounts.withIndex()
        .sortedWith(
            compareBy<IndexedValue<AccountWithCards>> { indexed ->
                rankByKey[AccountOrderKey.of(indexed.value.account.id)] ?: Int.MAX_VALUE
            }.thenBy { it.index },
        )
        .map { it.value }
}

/**
 * Drops hidden accounts (matched by opaque [AccountOrderKey] hashes) while
 * preserving the already-applied order of the remaining items.
 */
fun filterHiddenAccounts(
    accounts: List<AccountWithCards>,
    hiddenKeys: Set<String>,
): List<AccountWithCards> {
    if (hiddenKeys.isEmpty() || accounts.isEmpty()) return accounts
    return accounts.filterNot { item ->
        AccountOrderKey.of(item.account.id) in hiddenKeys
    }
}

/**
 * Resolves the focused account for the balance hero. Returns null for the
 * "total" pseudo-key, hidden accounts, missing accounts and invalid keys.
 */
fun resolveFocusAccount(
    visibleAccounts: List<AccountWithCards>,
    focusKey: String,
): AccountWithCards? {
    if (focusKey.isEmpty() || focusKey == AccountOrderKey.FOCUS_TOTAL) return null
    return visibleAccounts.firstOrNull { item ->
        AccountOrderKey.of(item.account.id) == focusKey
    }
}

/**
 * Returns the effective focus key for display. Falls back to
 * [AccountOrderKey.FOCUS_TOTAL] when the saved account is hidden, missing or
 * invalid, without rewriting the stored preference.
 */
fun resolveEffectiveFocusKey(
    visibleAccounts: List<AccountWithCards>,
    hiddenKeys: Set<String>,
    focusKey: String,
): String {
    if (focusKey.isEmpty() || focusKey == AccountOrderKey.FOCUS_TOTAL) {
        return AccountOrderKey.FOCUS_TOTAL
    }
    if (focusKey in hiddenKeys) return AccountOrderKey.FOCUS_TOTAL
    val exists = visibleAccounts.any { item ->
        AccountOrderKey.of(item.account.id) == focusKey
    }
    return if (exists) focusKey else AccountOrderKey.FOCUS_TOTAL
}
