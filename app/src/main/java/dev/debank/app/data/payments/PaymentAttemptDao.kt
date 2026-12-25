package dev.debank.app.data.payments

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentAttemptDao {
    @Query("SELECT * FROM payment_attempts ORDER BY updated_at_ms DESC")
    fun observeAll(): Flow<List<PaymentAttemptEntity>>

    @Query("SELECT * FROM payment_attempts WHERE `key` = :key")
    suspend fun get(key: String): PaymentAttemptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(attempt: PaymentAttemptEntity)
}
