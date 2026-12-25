package dev.debank.app.data

import androidx.room.withTransaction
import dev.debank.app.data.db.CardEntity
import dev.debank.app.data.db.DebankDatabase
import dev.debank.app.data.db.SyncStateEntity
import dev.debank.core.client.TBankClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class AccountsRepository(
    private val db: DebankDatabase,
    private val client: TBankClient,
) {
    private val accountDao = db.accountDao()
    private val syncDao = db.syncDao()

    fun observeAccountsWithCards(): Flow<List<AccountWithCards>> =
        combine(accountDao.observeAccounts(), accountDao.observeCards()) { accounts, cards ->
            val cardsByAccount = cards.groupBy { it.accountId }
            accounts.map { account ->
                AccountWithCards(
                    account = account.toView(),
                    cards = cardsByAccount[account.id].orEmpty().map { it.toView() },
                )
            }
        }

    suspend fun refresh() {
        val accounts = client.accounts.all()
        val now = System.currentTimeMillis()
        val accountEntities = accounts.mapIndexed { index, account ->
            account.toEntity(sortOrder = index, updatedAt = now)
        }
        val cardEntities = ArrayList<CardEntity>()
        var cardOrder = 0
        for (account in accounts) {
            account.allCards.forEachIndexed { cardIndex, card ->
                cardEntities += card.toEntity(
                    accountId = account.id,
                    index = cardIndex,
                    sortOrder = cardOrder++,
                    updatedAt = now,
                )
            }
        }
        db.withTransaction {
            accountDao.clearCards()
            accountDao.clearAccounts()
            accountDao.upsertAccounts(accountEntities)
            accountDao.upsertCards(cardEntities)
            syncDao.putSync(SyncStateEntity(SYNC_KEY, now.toString()))
        }
    }

    suspend fun clearCache() {
        db.withTransaction {
            accountDao.clearCards()
            accountDao.clearAccounts()
            syncDao.clearSync(SYNC_KEY)
        }
    }

    private companion object {
        const val SYNC_KEY = "accounts"
    }
}
