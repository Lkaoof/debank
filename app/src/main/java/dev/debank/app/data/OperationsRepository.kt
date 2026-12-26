package dev.debank.app.data

import androidx.room.withTransaction
import dev.debank.app.data.db.DebankDatabase
import dev.debank.app.data.db.OperationEntity
import dev.debank.app.data.db.SyncStateEntity
import dev.debank.core.client.TBankClient
import dev.debank.core.model.Period
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class OperationsRepository(
    private val db: DebankDatabase,
    private val client: TBankClient,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val operationDao = db.operationDao()
    private val syncDao = db.syncDao()
    private val refreshMutex = Mutex()
    private val inFlightLock = Any()
    private var inFlight: CompletableDeferred<Unit>? = null

    fun observeOperations(startMs: Long, query: String): Flow<List<OperationView>> {
        val trimmed = query.trim()
        val rows = if (trimmed.isEmpty()) {
            operationDao.observeOperationsSince(startMs)
        } else {
            operationDao.observeOperationsSearch(startMs, trimmed)
        }
        return rows
            .map { list -> list.map { it.toView() } }
            .flowOn(dispatcher)
    }

    fun observeRecentOperations(
        startMs: Long,
        limit: Int,
    ): Flow<List<OperationView>> =
        operationDao.observeRecentOperations(startMs, limit)
            .map { list -> list.map { it.toView() } }
            .flowOn(dispatcher)

    fun observeTransferOperations(startMs: Long): Flow<List<OperationView>> =
        operationDao.observeTransferOperationsSince(startMs)
            .map { list -> list.map { it.toView() } }
            .flowOn(dispatcher)

    /**
     * Refreshes history using the existing 90-day/48-hour overlap window.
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
                val period = if (lastSync == null) {
                    Period.lastDays(FIRST_SYNC_DAYS, now)
                } else {
                    val start = maxOf(lastSync - OVERLAP_MS, now - MAX_RANGE_MS).coerceAtMost(now)
                    Period(start, now)
                }
                val operations = client.operations.history(period)
                val entities = withContext(dispatcher) { operations.map { it.toEntity(now) } }
                db.withTransaction {
                    val existing = operationDao.getAll().associateBy { it.id }
                    val changed = entities.filter { entity ->
                        existing[entity.id]?.sameContent(entity) != true
                    }
                    if (changed.isNotEmpty()) {
                        operationDao.upsertOperations(changed)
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

    suspend fun getOperation(id: String): OperationView? = withContext(dispatcher) {
        operationDao.getById(id)?.toView()
    }

    suspend fun clearCache() {
        refreshMutex.withLock {
            db.withTransaction {
                operationDao.clearOperations()
                syncDao.clearSync(SYNC_KEY)
            }
        }
    }

    private fun OperationEntity.sameContent(other: OperationEntity): Boolean =
        copy(updatedAt = 0L) == other.copy(updatedAt = 0L)

    companion object {
        private const val SYNC_KEY = "operations"
        private const val FIRST_SYNC_DAYS = 90
        private const val OVERLAP_MS = 48L * 60L * 60L * 1000L
        private const val MAX_RANGE_MS = 90L * 24L * 60L * 60L * 1000L
        private const val FRESH_FOR_MS = 30_000L
    }
}
