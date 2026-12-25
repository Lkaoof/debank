package dev.debank.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SyncDao {
    @Query("SELECT value FROM sync_state WHERE `key` = :key")
    suspend fun getSync(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSync(entry: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE `key` = :key")
    suspend fun clearSync(key: String)
}
