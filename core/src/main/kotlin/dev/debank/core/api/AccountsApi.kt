package dev.debank.core.api

import dev.debank.core.model.Account
import dev.debank.core.model.SourceAccount
import dev.debank.core.model.parseAccount
import dev.debank.core.protocol.Endpoints
import java.math.BigDecimal

class AccountsApi(private val caller: ApiCaller) {
    suspend fun all(): List<Account> {
        val data = caller.getJson(Endpoints.ACCOUNTS)
        return caller.offMain {
            val items = requireList(data, Endpoints.ACCOUNTS.path, "accounts")
            items.map(::parseAccount)
        }
    }

    suspend fun paymentSources(includeCredit: Boolean = true): List<SourceAccount> {
        val debit = mutableListOf<SourceAccount>()
        val credit = mutableListOf<SourceAccount>()
        for (account in all()) {
            val balance = account.balance?.value ?: BigDecimal.ZERO
            if (!account.isRub || balance.signum() <= 0) continue
            when (account.accountType) {
                "Current" -> debit.add(
                    SourceAccount(
                        id = account.id,
                        name = account.name,
                        balance = balance,
                        isCredit = false,
                    )
                )
                "Credit" -> if (includeCredit) {
                    credit.add(
                        SourceAccount(
                            id = account.id,
                            name = account.name,
                            balance = balance,
                            isCredit = true,
                        )
                    )
                }
            }
        }
        return debit + credit
    }

    suspend fun defaultSource(): String {
        val sources = paymentSources(includeCredit = false)
        if (sources.isEmpty()) {
            throw NoSourceAccountException("no RUB current account with a positive balance")
        }
        return sources[0].id
    }
}
