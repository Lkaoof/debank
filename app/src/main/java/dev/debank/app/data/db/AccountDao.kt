package dev.debank.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY sortOrder, id")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM cards ORDER BY sortOrder, cardKey")
    fun observeCards(): Flow<List<CardEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun getAccounts(): List<AccountEntity>

    @Query("SELECT * FROM cards")
    suspend fun getCards(): List<CardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccounts(accounts: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCards(cards: List<CardEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccounts(accounts: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCards(cards: List<CardEntity>)

    @Update
    suspend fun updateAccounts(accounts: List<AccountEntity>)

    @Update
    suspend fun updateCards(cards: List<CardEntity>)

    @Query("DELETE FROM accounts WHERE id IN (:ids)")
    suspend fun deleteAccountsByIds(ids: List<String>)

    @Query("DELETE FROM cards WHERE cardKey IN (:cardKeys)")
    suspend fun deleteCardsByKeys(cardKeys: List<String>)

    @Query("DELETE FROM accounts")
    suspend fun clearAccounts()

    @Query("DELETE FROM cards")
    suspend fun clearCards()
}
