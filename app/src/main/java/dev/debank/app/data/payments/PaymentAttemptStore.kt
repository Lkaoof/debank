package dev.debank.app.data.payments

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

interface PaymentAttemptStore {
    fun observeAll(): Flow<List<PaymentAttempt>>
    suspend fun get(key: String): PaymentAttempt?
    suspend fun save(attempt: PaymentAttempt)
}

class RoomPaymentAttemptStore(
    private val dao: PaymentAttemptDao,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : PaymentAttemptStore {
    override fun observeAll(): Flow<List<PaymentAttempt>> =
        dao.observeAll()
            .map { rows -> rows.map { it.toPaymentAttempt() } }
            .flowOn(dispatcher)

    override suspend fun get(key: String): PaymentAttempt? = dao.get(key)?.toPaymentAttempt()

    override suspend fun save(attempt: PaymentAttempt) {
        dao.upsert(attempt.toPaymentAttemptEntity())
    }
}

internal fun PaymentAttempt.toPaymentAttemptEntity(): PaymentAttemptEntity = PaymentAttemptEntity(
    key = key,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    status = status.wire,
    recipientLabel = recipientLabel,
    recipientPhone = recipientPhone,
    provider = provider,
    sourceAccountId = sourceAccountId,
    sourceAccountName = sourceAccountName,
    amountMinor = amountMinor,
    commissionMinor = commissionMinor,
    totalMinor = totalMinor,
    currency = currency,
    payParametersJson = payParametersJson,
    paymentId = paymentId,
    pendingTicket = pendingTicket,
    pendingInitialOperation = pendingInitialOperation,
    pendingConfirmationType = pendingConfirmationType,
    pendingCodeLength = pendingCodeLength,
    confirmAttemptsUsed = confirmAttemptsUsed,
    lastError = lastError,
    kind = kind.wire,
)

internal fun PaymentAttemptEntity.toPaymentAttempt(): PaymentAttempt = PaymentAttempt(
    key = key,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    status = PaymentAttemptStatus.fromWire(status),
    recipientLabel = recipientLabel,
    recipientPhone = recipientPhone,
    provider = provider,
    sourceAccountId = sourceAccountId,
    sourceAccountName = sourceAccountName,
    amountMinor = amountMinor,
    commissionMinor = commissionMinor,
    totalMinor = totalMinor,
    currency = currency,
    payParametersJson = payParametersJson,
    paymentId = paymentId,
    pendingTicket = pendingTicket,
    pendingInitialOperation = pendingInitialOperation,
    pendingConfirmationType = pendingConfirmationType,
    pendingCodeLength = pendingCodeLength,
    confirmAttemptsUsed = confirmAttemptsUsed,
    lastError = lastError,
    kind = PaymentAttemptKind.fromWire(kind),
)
