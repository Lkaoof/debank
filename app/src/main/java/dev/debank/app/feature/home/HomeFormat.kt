package dev.debank.app.feature.home

import dev.debank.app.data.AccountWithCards
import java.util.Locale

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

fun accountStatusLabel(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.equals("active", ignoreCase = true)) return null
    return trimmed
}

fun isCreditAccount(raw: String): Boolean =
    raw.trim().equals("Credit", ignoreCase = true)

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
