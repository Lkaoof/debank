package dev.debank.app.data

import androidx.room.withTransaction
import dev.debank.app.data.db.DebankDatabase
import dev.debank.app.data.db.SyncStateEntity
import dev.debank.core.client.TBankClient
import dev.debank.core.model.Period
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class OperationsRepository(
    private val db: DebankDatabase,
    private val client: TBankClient,
) {
    private val operationDao = db.operationDao()
    private val syncDao = db.syncDao()

    fun observeOperations(startMs: Long, query: String): Flow<List<OperationView>> {
        val trimmed = query.trim()
        return operationDao.observeOperationsSince(startMs, trimmed)
            .map { entities -> entities.map { it.toView() } }
    }

    suspend fun refresh() {
        val now = System.currentTimeMillis()
        val lastSync = syncDao.getSync(SYNC_KEY)?.toLongOrNull()
        val period = if (lastSync == null) {
            Period.lastDays(FIRST_SYNC_DAYS, now)
        } else {
            val start = maxOf(lastSync - OVERLAP_MS, now - MAX_RANGE_MS).coerceAtMost(now)
            Period(start, now)
        }
        val operations = client.operations.history(period)
        val entities = operations.map { it.toEntity(now) }
        db.withTransaction {
            operationDao.upsertOperations(entities)
            syncDao.putSync(SyncStateEntity(SYNC_KEY, now.toString()))
        }
    }

    suspend fun getOperation(id: String): OperationView? =
        operationDao.getById(id)?.toView()

    suspend fun clearCache() {
        db.withTransaction {
            operationDao.clearOperations()
            syncDao.clearSync(SYNC_KEY)
        }
    }

    companion object {
        private const val SYNC_KEY = "operations"
        private const val FIRST_SYNC_DAYS = 90
        private const val OVERLAP_MS = 48L * 60L * 60L * 1000L
        private const val MAX_RANGE_MS = 90L * 24L * 60L * 60L * 1000L
    }
}
