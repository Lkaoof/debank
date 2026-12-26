package dev.debank.app.data

import androidx.room.withTransaction
import dev.debank.app.data.db.CardEntity
import dev.debank.app.data.db.DebankDatabase
import dev.debank.app.data.db.SyncStateEntity
import dev.debank.core.client.TBankClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AccountsRepository(
    private val db: DebankDatabase,
    private val client: TBankClient,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val accountDao = db.accountDao()
    private val syncDao = db.syncDao()
    private val refreshMutex = Mutex()
    private val inFlightLock = Any()
    private var inFlight: CompletableDeferred<Unit>? = null

    fun observeAccountsWithCards(): Flow<List<AccountWithCards>> =
        combine(accountDao.observeAccounts(), accountDao.observeCards()) { accounts, cards ->
            val cardsByAccount = cards.groupBy { it.accountId }
            accounts.map { account ->
                AccountWithCards(
                    account = account.toView(),
                    cards = cardsByAccount[account.id].orEmpty().map { it.toView() },
                )
            }
        }.flowOn(dispatcher)

    /**
     * Refreshes accounts/cards in place (no clear-and-reinsert gap for observers).
     * Automatic calls are throttled briefly; explicit pull-to-refresh passes [force] = true.
     */
    suspend fun refresh(force: Boolean = false) {
        val (pending, isLeader) = synchronized(inFlightLock) {
            val current = inFlight
            if (current != null) {
                current to false
            } else {
                val created = CompletableDeferred<Unit>()
                inFlight = created
                created to true
            }
        }
        if (!isLeader) {
            pending.await()
            return
        }
        try {
            refreshMutex.withLock {
                val now = System.currentTimeMillis()
                val lastSync = syncDao.getSync(SYNC_KEY)?.toLongOrNull()
                if (!force && lastSync != null && now >= lastSync && now - lastSync < FRESH_FOR_MS) {
                    return@withLock
                }
                val accounts = client.accounts.all()
                val (accountEntities, cardEntities) = withContext(dispatcher) {
                    val accountRows = accounts.mapIndexed { index, account ->
                        account.toEntity(sortOrder = index, updatedAt = now)
                    }
                    val cardRows = ArrayList<CardEntity>()
                    var cardOrder = 0
                    for (account in accounts) {
                        account.allCards.forEachIndexed { cardIndex, card ->
                            cardRows += card.toEntity(
                                accountId = account.id,
                                index = cardIndex,
                                sortOrder = cardOrder++,
                                updatedAt = now,
                            )
                        }
                    }
                    accountRows to cardRows
                }
                db.withTransaction {
                    val existingAccounts = accountDao.getAccounts()
                    val existingCards = accountDao.getCards()
                    val newAccountIds = accountEntities.mapTo(HashSet()) { it.id }
                    val staleAccountIds = existingAccounts.map { it.id }
                        .filter { it !in newAccountIds }
                    if (staleAccountIds.isNotEmpty()) {
                        accountDao.deleteAccountsByIds(staleAccountIds)
                    }
                    val newCardKeys = cardEntities.mapTo(HashSet()) { it.cardKey }
                    val staleCardKeys = existingCards.map { it.cardKey }
                        .filter { it !in newCardKeys }
                    if (staleCardKeys.isNotEmpty()) {
                        accountDao.deleteCardsByKeys(staleCardKeys)
                    }
                    val existingAccountIds = existingAccounts.mapTo(HashSet()) { it.id }
                    val existingCardKeys = existingCards.mapTo(HashSet()) { it.cardKey }
                    val accountsToUpdate =
                        accountEntities.filter { it.id in existingAccountIds }
                    val accountsToInsert =
                        accountEntities.filter { it.id !in existingAccountIds }
                    if (accountsToUpdate.isNotEmpty()) {
                        accountDao.updateAccounts(accountsToUpdate)
                    }
                    if (accountsToInsert.isNotEmpty()) {
                        accountDao.insertAccounts(accountsToInsert)
                    }
                    val cardsToUpdate = cardEntities.filter { it.cardKey in existingCardKeys }
                    val cardsToInsert = cardEntities.filter { it.cardKey !in existingCardKeys }
                    if (cardsToUpdate.isNotEmpty()) {
                        accountDao.updateCards(cardsToUpdate)
                    }
                    if (cardsToInsert.isNotEmpty()) {
                        accountDao.insertCards(cardsToInsert)
                    }
                    syncDao.putSync(SyncStateEntity(SYNC_KEY, now.toString()))
                }
            }
            pending.complete(Unit)
        } catch (e: Throwable) {
            pending.completeExceptionally(e)
            throw e
        } finally {
            synchronized(inFlightLock) {
                if (inFlight === pending) inFlight = null
            }
        }
    }

    suspend fun clearCache() {
        refreshMutex.withLock {
            db.withTransaction {
                accountDao.clearCards()
                accountDao.clearAccounts()
                syncDao.clearSync(SYNC_KEY)
            }
        }
    }

    private companion object {
        const val SYNC_KEY = "accounts"
        const val FRESH_FOR_MS = 30_000L
    }
}
