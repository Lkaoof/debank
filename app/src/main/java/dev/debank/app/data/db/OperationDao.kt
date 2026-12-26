package dev.debank.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

private const val LIST_COLUMNS = """
    id, accountId, type, status, amountMinor, currency, description, categoryName,
    merchant, mcc, cardMasked, operationTimeMs, debitingTimeMs, hasReceipt
"""

@Dao
interface OperationDao {
    @Query(
        """
        SELECT $LIST_COLUMNS FROM operations
        WHERE effectiveTimeMs >= :startMs
        ORDER BY effectiveTimeMs DESC, id DESC
        """,
    )
    fun observeOperationsSince(startMs: Long): Flow<List<OperationListRow>>

    @Query(
        """
        SELECT $LIST_COLUMNS FROM operations
        WHERE effectiveTimeMs >= :startMs
          AND (description LIKE '%' || :query || '%'
               OR merchant LIKE '%' || :query || '%'
               OR categoryName LIKE '%' || :query || '%')
        ORDER BY effectiveTimeMs DESC, id DESC
        """,
    )
    fun observeOperationsSearch(
        startMs: Long,
        query: String,
    ): Flow<List<OperationListRow>>

    @Query(
        """
        SELECT $LIST_COLUMNS FROM operations
        WHERE effectiveTimeMs >= :startMs
        ORDER BY effectiveTimeMs DESC, id DESC
        LIMIT :limit
        """,
    )
    fun observeRecentOperations(
        startMs: Long,
        limit: Int,
    ): Flow<List<OperationListRow>>

    @Query(
        """
        SELECT $LIST_COLUMNS FROM operations
        WHERE effectiveTimeMs >= :startMs AND isTransfer = 1
        ORDER BY effectiveTimeMs DESC, id DESC
        """,
    )
    fun observeTransferOperationsSince(startMs: Long): Flow<List<OperationListRow>>

    @Query("SELECT * FROM operations WHERE id = :id")
    suspend fun getById(id: String): OperationEntity?

    @Query("SELECT * FROM operations")
    suspend fun getAll(): List<OperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOperations(operations: List<OperationEntity>)

    @Query("DELETE FROM operations")
    suspend fun clearOperations()
}
