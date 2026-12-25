package dev.debank.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OperationDao {
    @Query(
        """
        SELECT * FROM operations
        WHERE COALESCE(operationTimeMs, debitingTimeMs) >= :startMs
          AND (:query = '' OR description LIKE '%' || :query || '%'
               OR merchant LIKE '%' || :query || '%'
               OR categoryName LIKE '%' || :query || '%')
        ORDER BY COALESCE(operationTimeMs, debitingTimeMs) DESC, id DESC
        """,
    )
    fun observeOperationsSince(startMs: Long, query: String): Flow<List<OperationEntity>>

    @Query("SELECT * FROM operations WHERE id = :id")
    suspend fun getById(id: String): OperationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOperations(operations: List<OperationEntity>)

    @Query("DELETE FROM operations")
    suspend fun clearOperations()
}
