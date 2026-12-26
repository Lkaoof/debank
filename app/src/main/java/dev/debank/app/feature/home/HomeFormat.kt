package dev.debank.app.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import dev.debank.app.R
import dev.debank.app.data.AccountWithCards
import java.util.Locale

@Immutable
data class CurrencyTotal(
    val currency: String,
    val totalMinor: Long,
)

fun accountTypeLabel(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
    "current" -> "Текущий"
    "credit" -> "Кредитный"
    "saving" -> "Накопительный"
    "deposit" -> "Вклад"
    "externalaccount", "external_account" -> "Внешний"
    else -> raw.trim().ifEmpty { "Счёт" }
}

@DrawableRes
fun accountIconRes(raw: String): Int = when (raw.trim().lowercase(Locale.ROOT)) {
    "current" -> R.drawable.ic_account_wallet
    "credit" -> R.drawable.ic_account_credit
    "saving" -> R.drawable.ic_account_savings
    "deposit" -> R.drawable.ic_account_deposit
    "externalaccount", "external_account" -> R.drawable.ic_account_external
    else -> R.drawable.ic_account_default
}

fun accountStatusLabel(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.equals("active", ignoreCase = true)) return null
    return trimmed
}

fun isCreditAccount(raw: String): Boolean =
    raw.trim().equals("Credit", ignoreCase = true)

const val CARD_PALETTE_SLOTS: Int = 4

/** Deterministic palette slot for card/account art, stable across processes. */
fun cardPaletteSlot(key: String, slots: Int = CARD_PALETTE_SLOTS): Int {
    if (slots <= 1) return 0
    val hash = key.ifEmpty { "card" }.hashCode()
    return (hash and Int.MAX_VALUE) % slots
}

fun totalByCurrency(accounts: List<AccountWithCards>): List<CurrencyTotal> {
    val sums = LinkedHashMap<String, Long>()
    for (item in accounts) {
        val balance = item.account.balanceMinor ?: continue
        val currency = item.account.currency.trim().uppercase(Locale.ROOT).ifEmpty { "RUB" }
        sums[currency] = (sums[currency] ?: 0L) + balance
    }
    return sums.map { CurrencyTotal(it.key, it.value) }
        .sortedWith(
            compareBy<CurrencyTotal> { if (it.currency == "RUB" || it.currency == "RUR") 0 else 1 }
                .thenBy { it.currency },
        )
}
