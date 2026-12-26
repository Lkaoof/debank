package dev.debank.app.data.payments

import com.google.common.truth.Truth.assertThat
import dev.debank.app.util.ErrorMessages
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.PaymentOutcomeUnknownException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.BillPayment
import dev.debank.core.model.Commission
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.Money
import dev.debank.core.model.PaymentCompleted
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.PaymentResult
import dev.debank.core.model.PreparedPayment
import dev.debank.core.model.Provider
import dev.debank.core.model.QrResolution
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer
import dev.debank.core.protocol.Formats
import java.math.BigDecimal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Test

class PaymentJournalTest {

    private val recipient = Recipient(
        phone = "+79990001122",
        maskedName = "Мария И.",
        bankName = "Т-Банк",
        bankId = "bank-1",
        pointerLinkId = "link-1",
        workflowType = "tbank_inner",
        isDefaultBank = true,
        isTbank = true,
    )

    private data class Execution(val prepared: PreparedPayment, val key: String)
    private data class Confirmation(val pending: AwaitingConfirmation, val code: String)

    private class FakeStore : PaymentAttemptStore {
        private val state = MutableStateFlow<List<PaymentAttempt>>(emptyList())
        val history = mutableListOf<PaymentAttempt>()

        override fun observeAll(): Flow<List<PaymentAttempt>> =
            state.map { rows -> rows.sortedByDescending { it.updatedAtMs } }

        override suspend fun get(key: String): PaymentAttempt? =
            state.value.firstOrNull { it.key == key }

        override suspend fun save(attempt: PaymentAttempt) {
            history += attempt
            state.value = state.value.filterNot { it.key == attempt.key } + attempt
        }

        fun latest(key: String): PaymentAttempt? = state.value.firstOrNull { it.key == key }
    }

    private class FakeGateway : PaymentGateway {
        val preparedOrders = mutableListOf<SbpTransfer>()
        val preparedQrOrders = mutableListOf<PaymentOrder>()
        val executions = mutableListOf<Execution>()
        val confirmations = mutableListOf<Confirmation>()
        var keyCalls = 0
            private set
        private var keyCounter = 0

        var resolveQrHandler: suspend (String) -> QrResolution = { QrResolution() }
        var prepareHandler: (SbpTransfer) -> PreparedPayment = { defaultPrepared(it) }
        var prepareOrderHandler: (PaymentOrder) -> PreparedPayment = { defaultOrderPrepared(it) }
        var executeHandler: suspend (PreparedPayment, String) -> PaymentResult = { _, key ->
            PaymentCompleted(paymentId = "pay-default", idempotencyKey = key)
        }
        var confirmHandler: suspend (AwaitingConfirmation, String) -> PaymentResult = { pending, _ ->
            PaymentCompleted(paymentId = "pay-confirmed", idempotencyKey = pending.idempotencyKey)
        }

        override suspend fun resolvePhone(phone: String): List<Recipient> = listOf(
            Recipient(
                phone = Formats.normalizePhone(phone),
                maskedName = "Мария И.",
                bankName = "Т-Банк",
                pointerLinkId = "link-1",
                isDefaultBank = true,
                isTbank = true,
            ),
        )

        override suspend fun resolveQr(qr: String): QrResolution = resolveQrHandler(qr)

        override suspend fun prepareTransfer(order: SbpTransfer): PreparedPayment {
            preparedOrders += order
            return prepareHandler(order)
        }

        override suspend fun prepareOrder(order: PaymentOrder): PreparedPayment {
            preparedQrOrders += order
            return prepareOrderHandler(order)
        }

        override suspend fun execute(
            prepared: PreparedPayment,
            idempotencyKey: String,
        ): PaymentResult {
            executions += Execution(prepared, idempotencyKey)
            return executeHandler(prepared, idempotencyKey)
        }

        override suspend fun confirm(
            pending: AwaitingConfirmation,
            code: String,
        ): PaymentResult {
            confirmations += Confirmation(pending, code)
            return confirmHandler(pending, code)
        }

        override fun newIdempotencyKey(): String {
            keyCalls++
            keyCounter++
            return "key-$keyCounter"
        }

        override suspend fun receiptPdf(paymentId: String): ByteArray = byteArrayOf(1, 2, 3)
    }

    private class Harness(
        val store: FakeStore = FakeStore(),
        val gateway: FakeGateway = FakeGateway(),
        val journal: PaymentJournal,
    )

    private fun harness(
        store: FakeStore = FakeStore(),
        gateway: FakeGateway = FakeGateway(),
    ): Harness {
        var now = 1_000L
        val clock = { now += 10; now }
        return Harness(store, gateway, PaymentJournal(store, gateway, clock))
    }

    private suspend fun captureThrowable(block: suspend () -> Unit): Throwable? =
        try {
            block()
            null
        } catch (e: Throwable) {
            e
        }

    private suspend fun PaymentJournal.transferQuote(
        amount: BigDecimal = BigDecimal("1000"),
        message: String = "",
    ): TransferQuote = prepareTransfer(
        phone = "8 (999) 000-11-22",
        recipient = recipient,
        amount = amount,
        sourceAccountId = "acc-1",
        sourceAccountName = "Дебетовая",
        message = message,
    )

    @Test
    fun `prepareTransfer computes quote summary and sends normalized order`() = runTest {
        val h = harness()
        val quote = h.journal.transferQuote(message = "Привет")

        assertThat(quote.recipientLabel).isEqualTo("Мария И. · Т-Банк")
        assertThat(quote.recipientPhone).isEqualTo("+79990001122")
        assertThat(quote.provider).isEqualTo("p2p-anybank")
        assertThat(quote.sourceAccountId).isEqualTo("acc-1")
        assertThat(quote.sourceAccountName).isEqualTo("Дебетовая")
        assertThat(quote.amountMinor).isEqualTo(100_000L)
        assertThat(quote.commissionMinor).isEqualTo(1_000L)
        assertThat(quote.totalMinor).isEqualTo(101_000L)
        assertThat(quote.currency).isEqualTo("RUB")
        assertThat(quote.summary).isEqualTo(
            TransferSummary(
                recipientLabel = "Мария И. · Т-Банк",
                recipientPhone = "+79990001122",
                provider = "p2p-anybank",
                sourceAccountId = "acc-1",
                sourceAccountName = "Дебетовая",
                amountMinor = 100_000L,
                commissionMinor = 1_000L,
                totalMinor = 101_000L,
                currency = "RUB",
            ),
        )

        val order = h.gateway.preparedOrders.single()
        assertThat(order.phone).isEqualTo("+79990001122")
        assertThat(order.amount.compareTo(BigDecimal("1000"))).isEqualTo(0)
        assertThat(order.message).isEqualTo("Привет")
        assertThat(order.recipient).isEqualTo(recipient)
        assertThat(order.sourceAccount).isEqualTo("acc-1")
    }

    @Test
    fun `prepareTransfer falls back for nameless non-tbank recipient`() = runTest {
        val h = harness()
        val anonymous = Recipient(
            phone = "+79995550000",
            maskedName = "",
            bankName = "",
            isTbank = false,
        )
        val quote = h.journal.prepareTransfer(
            phone = "+79995550000",
            recipient = anonymous,
            amount = BigDecimal("1"),
            sourceAccountId = "acc-1",
            sourceAccountName = "Дебетовая",
        )
        assertThat(quote.recipientLabel).isEqualTo("Получатель · СБП")
    }

    @Test
    fun `execute persists EXECUTING before call and resends same key and payParameters`() = runTest {
        val h = harness()
        val quote = h.journal.transferQuote(message = "Привет")
        var statusDuringCall: PaymentAttemptStatus? = null
        var persistedDuringCall: PaymentAttempt? = null
        h.gateway.executeHandler = { _, key ->
            persistedDuringCall = h.store.latest(key)
            statusDuringCall = persistedDuringCall?.status
            PaymentCompleted(paymentId = "pay-1", idempotencyKey = key)
        }

        val attempt = h.journal.executeTransfer(quote)

        assertThat(statusDuringCall).isEqualTo(PaymentAttemptStatus.EXECUTING)
        assertThat(persistedDuringCall).isNotNull()
        assertThat(persistedDuringCall!!.key).isEqualTo("key-1")
        assertThat(h.store.history.first().status).isEqualTo(PaymentAttemptStatus.EXECUTING)
        assertThat(h.gateway.keyCalls).isEqualTo(1)

        val executed = h.gateway.executions.single()
        assertThat(executed.key).isEqualTo(attempt.key)
        assertThat(executed.key).isEqualTo("key-1")
        assertThat(executed.prepared.payParameters)
            .isEqualTo(quote.prepared.payParameters)
        assertThat(executed.prepared.payParameters.keys.toList())
            .isEqualTo(quote.prepared.payParameters.keys.toList())
        assertThat(executed.prepared.sourceAccount).isEqualTo("acc-1")
        assertThat(executed.prepared.order).isInstanceOf(BillPayment::class.java)

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(attempt.paymentId).isEqualTo("pay-1")
        assertThat(attempt.payParametersJson).isEqualTo(persistedDuringCall!!.payParametersJson)
        assertThat(attempt.amountMinor).isEqualTo(100_000L)
        assertThat(attempt.commissionMinor).isEqualTo(1_000L)
        assertThat(attempt.totalMinor).isEqualTo(101_000L)
        assertThat(attempt.lastError).isEmpty()
        assertThat(attempt.kind).isEqualTo(PaymentAttemptKind.TRANSFER)
        assertThat(persistedDuringCall!!.kind).isEqualTo(PaymentAttemptKind.TRANSFER)
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
        assertThat(h.journal.get("key-1")).isEqualTo(attempt)
        assertThat(h.journal.attempts.first().single()).isEqualTo(attempt)
    }

    @Test
    fun `executeTransfer persists QR kind and preserves it through confirmation and verify`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-qr-pending",
            )
        }
        h.gateway.confirmHandler = { pending, _ ->
            PaymentCompleted(paymentId = "pay-qr-done", idempotencyKey = pending.idempotencyKey)
        }

        val awaiting = h.journal.executeTransfer(
            h.journal.transferQuote(),
            kind = PaymentAttemptKind.QR,
        )
        assertThat(awaiting.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(awaiting.kind).isEqualTo(PaymentAttemptKind.QR)
        assertThat(h.store.history.first().kind).isEqualTo(PaymentAttemptKind.QR)
        assertThat(h.store.latest(awaiting.key)!!.kind).isEqualTo(PaymentAttemptKind.QR)

        val confirmed = h.journal.confirmCode(awaiting.key, "1234")
        assertThat(confirmed.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(confirmed.kind).isEqualTo(PaymentAttemptKind.QR)
        assertThat(h.store.latest(awaiting.key)!!.kind).isEqualTo(PaymentAttemptKind.QR)
    }

    @Test
    fun `verifyStatus preserves QR kind on unknown and completed attempts`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, _ ->
            throw PaymentOutcomeUnknownException("key-1", RuntimeException("timeout"))
        }

        val unknown = h.journal.executeTransfer(
            h.journal.transferQuote(),
            kind = PaymentAttemptKind.QR,
        )
        assertThat(unknown.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(unknown.kind).isEqualTo(PaymentAttemptKind.QR)

        h.gateway.executeHandler = { _, key ->
            PaymentCompleted(paymentId = "pay-qr-verified", idempotencyKey = key)
        }
        val verified = h.journal.verifyStatus(unknown.key)
        assertThat(verified.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(verified.kind).isEqualTo(PaymentAttemptKind.QR)
        assertThat(h.store.latest(unknown.key)!!.kind).isEqualTo(PaymentAttemptKind.QR)
    }

    @Test
    fun `execute with AwaitingConfirmation persists pending fields`() = runTest {
        val h = harness()
        val quote = h.journal.transferQuote()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-pending",
            )
        }

        val attempt = h.journal.executeTransfer(quote)

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(attempt.paymentId).isEqualTo("pay-pending")
        assertThat(attempt.pendingTicket).isEqualTo("ticket-1")
        assertThat(attempt.pendingInitialOperation).isEqualTo("pay")
        assertThat(attempt.pendingConfirmationType).isEqualTo("SMSBYID")
        assertThat(attempt.pendingCodeLength).isEqualTo(4)
        assertThat(attempt.confirmAttemptsUsed).isEqualTo(0)
        assertThat(attempt.lastError).isEmpty()
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
    }

    @Test
    fun `wrong confirmation code increments attempts up to 3 and stays awaiting`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-pending",
            )
        }
        h.gateway.confirmHandler = { _, _ ->
            throw ApiException("WRONG_CODE", "Неверный код", 400)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())
        val expectedError = ErrorMessages.userMessage(ApiException("WRONG_CODE", "Неверный код", 400))

        val first = h.journal.confirmCode(awaiting.key, "1111")
        assertThat(first.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(first.confirmAttemptsUsed).isEqualTo(1)
        assertThat(first.lastError).isEqualTo(expectedError)
        assertThat(first.pendingTicket).isEqualTo("ticket-1")

        // Still under the limit: verification is not allowed and must not call /v1/pay.
        val unchangedVerify = h.journal.verifyStatus(awaiting.key)
        assertThat(unchangedVerify).isEqualTo(first)
        assertThat(h.gateway.executions).hasSize(1)

        val second = h.journal.confirmCode(awaiting.key, "2222")
        assertThat(second.confirmAttemptsUsed).isEqualTo(2)
        val third = h.journal.confirmCode(awaiting.key, "3333")
        assertThat(third.confirmAttemptsUsed).isEqualTo(3)
        assertThat(third.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)

        val blocked = h.journal.confirmCode(awaiting.key, "4444")
        assertThat(blocked).isEqualTo(third)
        assertThat(h.gateway.confirmations).hasSize(3)

        val pending = h.gateway.confirmations.first().pending
        assertThat(pending.idempotencyKey).isEqualTo("key-1")
        assertThat(pending.ticket).isEqualTo("ticket-1")
        assertThat(pending.initialOperation).isEqualTo("pay")
        assertThat(pending.confirmationType).isEqualTo("SMSBYID")
        assertThat(pending.codeLength).isEqualTo(4)
        assertThat(pending.paymentId).isEqualTo("pay-pending")

        val stored = h.store.latest(awaiting.key)!!
        assertThat(stored.toString()).doesNotContain("1111")
        assertThat(stored.toString()).doesNotContain("3333")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.gateway.executions).hasSize(1)
    }

    @Test
    fun `successful confirmation clears pending fields and completes`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-pending",
            )
        }
        h.gateway.confirmHandler = { pending, _ ->
            PaymentCompleted(paymentId = "pay-done", idempotencyKey = pending.idempotencyKey)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())

        val confirmed = h.journal.confirmCode(awaiting.key, "1234")

        assertThat(confirmed.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(confirmed.paymentId).isEqualTo("pay-done")
        assertThat(confirmed.pendingTicket).isEmpty()
        assertThat(confirmed.pendingInitialOperation).isEmpty()
        assertThat(confirmed.pendingConfirmationType).isEmpty()
        assertThat(confirmed.pendingCodeLength).isEqualTo(0)
        assertThat(confirmed.confirmAttemptsUsed).isEqualTo(0)
        assertThat(confirmed.lastError).isEmpty()
        assertThat(h.store.latest(awaiting.key)).isEqualTo(confirmed)
        assertThat(h.store.history.map { it.status }).containsExactly(
            PaymentAttemptStatus.EXECUTING,
            PaymentAttemptStatus.AWAITING_CONFIRMATION,
            PaymentAttemptStatus.COMPLETED,
        ).inOrder()
        assertThat(h.gateway.confirmations.single().code).isEqualTo("1234")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
    }

    @Test
    fun `unknown execute outcome persists UNKNOWN without a second call`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, _ ->
            throw PaymentOutcomeUnknownException("key-1", RuntimeException("timeout"))
        }

        val attempt = h.journal.executeTransfer(h.journal.transferQuote())

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(attempt.lastError).isEqualTo(PaymentJournal.UNKNOWN_OUTCOME_MESSAGE)
        assertThat(attempt.key).isEqualTo("key-1")
        assertThat(h.gateway.executions).hasSize(1)
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.store.history.map { it.status }).containsExactly(
            PaymentAttemptStatus.EXECUTING,
            PaymentAttemptStatus.UNKNOWN,
        ).inOrder()
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
    }

    @Test
    fun `process death while EXECUTING reconciles with same key and saved payParameters`() = runTest {
        val store = FakeStore()
        var now = 1_000L
        val clock = { now += 10; now }
        val firstGateway = FakeGateway()
        firstGateway.executeHandler = { _, _ ->
            throw IllegalStateException("process killed mid-flight")
        }
        val firstJournal = PaymentJournal(store, firstGateway, clock)
        val quote = firstJournal.transferQuote(
            amount = BigDecimal("250.50"),
            message = "Перевод",
        )

        val crash = captureThrowable { firstJournal.executeTransfer(quote) }
        assertThat(crash).isNull()
        val saved = store.latest("key-1")!!
        assertThat(saved.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(saved.lastError).isEqualTo(PaymentJournal.UNKNOWN_OUTCOME_MESSAGE)
        assertThat(firstGateway.executions).hasSize(1)

        // New process: fresh journal and gateway sharing only the persisted store.
        val secondGateway = FakeGateway()
        var completedKey = ""
        secondGateway.executeHandler = { _, key ->
            completedKey = key
            PaymentCompleted(paymentId = "pay-after-restart", idempotencyKey = key)
        }
        val secondJournal = PaymentJournal(store, secondGateway, clock)
        val verified = secondJournal.verifyStatus(saved.key)

        assertThat(secondGateway.keyCalls).isEqualTo(0)
        val resent = secondGateway.executions.single()
        assertThat(resent.key).isEqualTo(saved.key)
        assertThat(resent.key).isEqualTo("key-1")
        assertThat(completedKey).isEqualTo("key-1")
        assertThat(resent.prepared.payParameters.keys.toList())
            .isEqualTo(quote.prepared.payParameters.keys.toList())
        assertThat(resent.prepared.payParameters)
            .isEqualTo(quote.prepared.payParameters)
        assertThat(resent.prepared.sourceAccount).isEqualTo("acc-1")
        assertThat(verified.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(verified.paymentId).isEqualTo("pay-after-restart")
        assertThat(verified.pendingTicket).isEmpty()
        assertThat(verified.lastError).isEmpty()
        assertThat(store.latest(saved.key)).isEqualTo(verified)
    }

    @Test
    fun `verifyStatus never allocates a new key and keeps UNKNOWN on failure`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, _ ->
            throw PaymentOutcomeUnknownException("key-1", RuntimeException("timeout"))
        }
        val unknown = h.journal.executeTransfer(h.journal.transferQuote())
        assertThat(unknown.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)

        h.gateway.executeHandler = { _, _ ->
            throw ApiException("TEMP_UNAVAILABLE", "Банк недоступен", 503)
        }
        val failedVerify = h.journal.verifyStatus(unknown.key)
        assertThat(failedVerify.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(failedVerify.lastError).isEqualTo("Банк недоступен")
        assertThat(failedVerify.key).isEqualTo("key-1")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.gateway.executions.map { it.key }).containsExactly("key-1", "key-1")

        h.gateway.executeHandler = { _, key ->
            PaymentCompleted(paymentId = "pay-reconciled", idempotencyKey = key)
        }
        val completed = h.journal.verifyStatus(unknown.key)
        assertThat(completed.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(completed.paymentId).isEqualTo("pay-reconciled")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.gateway.executions).hasSize(3)
        assertThat(h.gateway.executions.map { it.key }).containsExactly(
            "key-1",
            "key-1",
            "key-1",
        )
        assertThat(h.gateway.executions.map { it.prepared.payParameters })
            .containsExactly(
                h.gateway.executions[0].prepared.payParameters,
                h.gateway.executions[0].prepared.payParameters,
                h.gateway.executions[0].prepared.payParameters,
            )

        // Completed attempts are terminal: verify is a no-op.
        val afterTerminal = h.journal.verifyStatus(unknown.key)
        assertThat(afterTerminal).isEqualTo(completed)
        assertThat(h.gateway.executions).hasSize(3)
        assertThat(h.gateway.keyCalls).isEqualTo(1)
    }

    @Test
    fun `exhausted confirmation attempts allow verify with same key then complete`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-old",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-pending",
            )
        }
        h.gateway.confirmHandler = { _, _ ->
            throw ApiException("WRONG_CODE", "Неверный код", 400)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())
        repeat(3) { index ->
            h.journal.confirmCode(awaiting.key, "000$index")
        }
        val exhausted = h.store.latest(awaiting.key)!!
        assertThat(exhausted.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(exhausted.confirmAttemptsUsed).isEqualTo(PaymentJournal.MAX_CONFIRM_ATTEMPTS)

        h.gateway.executeHandler = { _, key ->
            PaymentCompleted(paymentId = "pay-after-verify", idempotencyKey = key)
        }
        val verified = h.journal.verifyStatus(awaiting.key)

        assertThat(verified.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(verified.paymentId).isEqualTo("pay-after-verify")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.gateway.executions).hasSize(2)
        assertThat(h.gateway.executions.last().key).isEqualTo("key-1")
        assertThat(h.gateway.executions.last().prepared.payParameters)
            .isEqualTo(h.gateway.executions.first().prepared.payParameters)
    }

    @Test
    fun `session expired rethrows preserving state and recoverability`() = runTest {
        val h = harness()
        val quote = h.journal.transferQuote()
        h.gateway.executeHandler = { _, _ ->
            throw SessionExpiredException("SESSION_EXPIRED", "expired", 401)
        }

        val thrown = captureThrowable { h.journal.executeTransfer(quote) }
        assertThat(thrown).isInstanceOf(SessionExpiredException::class.java)
        val saved = h.store.latest("key-1")!!
        assertThat(saved.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(saved.lastError).isEqualTo("Сессия истекла. Войдите снова.")
        assertThat(h.gateway.keyCalls).isEqualTo(1)

        // A verify during a still-expired session rethrows and must not mutate the attempt.
        val historyBefore = h.store.history.size
        val thrownAgain = captureThrowable { h.journal.verifyStatus(saved.key) }
        assertThat(thrownAgain).isInstanceOf(SessionExpiredException::class.java)
        assertThat(h.store.latest(saved.key)).isEqualTo(saved)
        assertThat(h.store.history).hasSize(historyBefore)

        // After re-auth the same key and payParameters complete the payment.
        h.gateway.executeHandler = { _, key ->
            PaymentCompleted(paymentId = "pay-recovered", idempotencyKey = key)
        }
        val recovered = h.journal.verifyStatus(saved.key)
        assertThat(recovered.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(recovered.paymentId).isEqualTo("pay-recovered")
        assertThat(recovered.key).isEqualTo("key-1")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.gateway.executions.map { it.key })
            .containsExactly("key-1", "key-1", "key-1")
        h.gateway.executions.forEach { execution ->
            assertThat(execution.prepared.payParameters)
                .isEqualTo(quote.prepared.payParameters)
        }
    }

    @Test
    fun `idempotency key stays above persisted keys after clock or process reset`() = runTest {
        val store = FakeStore()
        val old = PaymentAttempt(
            key = "5000",
            createdAtMs = 1L,
            updatedAtMs = 1L,
            status = PaymentAttemptStatus.COMPLETED,
            recipientLabel = "Старый",
            recipientPhone = "+79990001122",
            provider = "p2p-anybank",
            sourceAccountId = "acc-1",
            sourceAccountName = "Дебетовая",
            amountMinor = 100L,
            commissionMinor = 0L,
            totalMinor = 100L,
            currency = "RUB",
            payParametersJson = "{}",
        )
        store.save(old)
        val gateway = FakeGateway()
        // FakeGateway restarts at "key-1" (non-numeric); journal must not reuse it or go below 5000.
        val journal = PaymentJournal(store, gateway) { 1_000L }

        val attempt = journal.executeTransfer(journal.transferQuote())

        assertThat(attempt.key.toLong()).isAtLeast(5001L)
        assertThat(attempt.key).isNotEqualTo(old.key)
        assertThat(store.latest(old.key)).isEqualTo(old)
    }

    @Test
    fun `confirmation completion without new paymentId keeps the pending id`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-from-ticket",
            )
        }
        h.gateway.confirmHandler = { pending, _ ->
            PaymentCompleted(paymentId = "", idempotencyKey = pending.idempotencyKey)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())

        val confirmed = h.journal.confirmCode(awaiting.key, "1234")

        assertThat(confirmed.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(confirmed.paymentId).isEqualTo("pay-from-ticket")
    }

    @Test
    fun `verify resend with same exhausted ticket does not reset attempts`() = runTest {
        val h = harness()
        val pending = AwaitingConfirmation(
            idempotencyKey = "key-1",
            ticket = "ticket-same",
            initialOperation = "pay",
            confirmationType = "SMSBYID",
            codeLength = 4,
            paymentId = "pay-pending",
        )
        h.gateway.executeHandler = { _, _ -> pending }
        h.gateway.confirmHandler = { _, _ -> throw ApiException("WRONG_CODE", "Неверный код", 400) }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())
        repeat(3) { index -> h.journal.confirmCode(awaiting.key, "000$index") }

        h.gateway.executeHandler = { _, _ -> pending }
        val verified = h.journal.verifyStatus(awaiting.key)

        assertThat(verified.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(verified.confirmAttemptsUsed).isEqualTo(PaymentJournal.MAX_CONFIRM_ATTEMPTS)
    }

    @Test
    fun `expired confirmation ticket becomes terminal failed`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-dead",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-dead",
            )
        }
        h.gateway.confirmHandler = { _, _ ->
            throw ApiException("TICKET_EXPIRED", "Срок действия подтверждения истёк", 400)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())

        val failed = h.journal.confirmCode(awaiting.key, "1234")

        assertThat(failed.status).isEqualTo(PaymentAttemptStatus.FAILED)
        assertThat(failed.pendingTicket).isEmpty()
        assertThat(failed.lastError).contains("истёк")
    }

    @Test
    fun `confirmation session expiry rethrows and leaves attempt awaiting`() = runTest {
        val h = harness()
        h.gateway.executeHandler = { _, key ->
            AwaitingConfirmation(
                idempotencyKey = key,
                ticket = "ticket-1",
                initialOperation = "pay",
                confirmationType = "SMSBYID",
                codeLength = 4,
                paymentId = "pay-pending",
            )
        }
        h.gateway.confirmHandler = { _, _ ->
            throw SessionExpiredException("SESSION_EXPIRED", "expired", 401)
        }
        val awaiting = h.journal.executeTransfer(h.journal.transferQuote())

        val thrown = captureThrowable { h.journal.confirmCode(awaiting.key, "1234") }

        assertThat(thrown).isInstanceOf(SessionExpiredException::class.java)
        val after = h.store.latest(awaiting.key)!!
        assertThat(after).isEqualTo(awaiting)
        assertThat(after.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
        assertThat(after.confirmAttemptsUsed).isEqualTo(0)
        assertThat(after.pendingTicket).isEqualTo("ticket-1")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
    }

    @Test
    fun `resolveQr delegates to gateway`() = runTest {
        val h = harness()
        var requested: String? = null
        val providers = listOf(
            Provider(id = "transfer-legal", name = "Юридическому лицу"),
            Provider(id = "provider-1", name = "Провайдер"),
        )
        val resolution = QrResolution(providers = providers, amount = Money(BigDecimal("73.5"), "RUB"))
        h.gateway.resolveQrHandler = { qr ->
            requested = qr
            resolution
        }

        val result = h.journal.resolveQr("ST00012|Name=Тест")

        assertThat(requested).isEqualTo("ST00012|Name=Тест")
        assertThat(result).isEqualTo(resolution)
        assertThat(h.gateway.preparedQrOrders).isEmpty()
    }

    @Test
    fun `prepareQr legal transfer computes quote and keeps Qr paidByPhoto`() = runTest {
        val h = harness()
        val order = LegalTransfer(
            amount = BigDecimal("123.45"),
            requisites = linkedMapOf(
                "addressee" to "ООО Ромашка",
                "bankAcnt" to "40702810000000000001",
                "bankName" to "Тест Банк",
                "bankBik" to "044525000",
                "nds" to "322",
                "comment" to "Оплата по счёту",
            ),
            fromQr = true,
            sourceAccount = "acc-1",
        )

        val quote = h.journal.prepareQr(
            order = order,
            label = "ООО Ромашка — Тест Банк",
            sourceAccountId = "acc-1",
            sourceAccountName = "Дебетовая",
        )

        assertThat(quote.recipientLabel).isEqualTo("ООО Ромашка — Тест Банк")
        assertThat(quote.recipientPhone).isEmpty()
        assertThat(quote.provider).isEqualTo("transfer-legal")
        assertThat(quote.sourceAccountId).isEqualTo("acc-1")
        assertThat(quote.sourceAccountName).isEqualTo("Дебетовая")
        assertThat(quote.amountMinor).isEqualTo(12_345L)
        assertThat(quote.commissionMinor).isEqualTo(0L)
        assertThat(quote.totalMinor).isEqualTo(12_345L)
        assertThat(quote.currency).isEqualTo("RUB")
        assertThat(quote.summary).isEqualTo(
            TransferSummary(
                recipientLabel = "ООО Ромашка — Тест Банк",
                recipientPhone = "",
                provider = "transfer-legal",
                sourceAccountId = "acc-1",
                sourceAccountName = "Дебетовая",
                amountMinor = 12_345L,
                commissionMinor = 0L,
                totalMinor = 12_345L,
                currency = "RUB",
            ),
        )
        assertThat(h.gateway.preparedQrOrders.single()).isEqualTo(order)
        assertThat(quote.prepared.payParameters["provider"]).isEqualTo("transfer-legal")
        assertThat(quote.prepared.payParameters["paidByPhoto"]).isEqualTo("QR")
        assertThat(quote.prepared.payParameters["paymentType"]).isNull()
    }

    @Test
    fun `prepareQr bill payment computes quote from provider order`() = runTest {
        val h = harness()
        val fields = linkedMapOf("account" to "123456", "comment" to "Оплата связи")
        val order = BillPayment(
            providerId = "provider-1",
            fields = fields,
            amount = BigDecimal("500.50"),
            sourceAccount = "acc-1",
        )

        val quote = h.journal.prepareQr(
            order = order,
            label = "Провайдер",
            sourceAccountId = "acc-1",
            sourceAccountName = "Дебетовая",
        )

        assertThat(quote.recipientLabel).isEqualTo("Провайдер")
        assertThat(quote.recipientPhone).isEmpty()
        assertThat(quote.provider).isEqualTo("provider-1")
        assertThat(quote.amountMinor).isEqualTo(50_050L)
        assertThat(quote.commissionMinor).isEqualTo(0L)
        assertThat(quote.totalMinor).isEqualTo(50_050L)
        assertThat(quote.currency).isEqualTo("RUB")
        assertThat(h.gateway.preparedQrOrders.single()).isEqualTo(order)
        assertThat(quote.prepared.payParameters["provider"]).isEqualTo("provider-1")
        assertThat(quote.prepared.payParameters["providerFields"]).isEqualTo(fields)
        assertThat(quote.prepared.payParameters["paymentType"]).isNull()
    }

    @Test
    fun `executeTransfer legal QR persists EXECUTING before call and uses same key and payParameters`() = runTest {
        val h = harness()
        val order = LegalTransfer(
            amount = BigDecimal("123.45"),
            requisites = linkedMapOf(
                "addressee" to "ООО Ромашка",
                "bankAcnt" to "40702810000000000001",
                "bankName" to "Тест Банк",
                "nds" to "322",
                "comment" to "Оплата по счёту",
            ),
            fromQr = true,
            sourceAccount = "acc-1",
        )
        val quote = h.journal.prepareQr(
            order = order,
            label = "ООО Ромашка — Тест Банк",
            sourceAccountId = "acc-1",
            sourceAccountName = "Дебетовая",
        )
        var statusDuringCall: PaymentAttemptStatus? = null
        var persistedDuringCall: PaymentAttempt? = null
        h.gateway.executeHandler = { _, key ->
            persistedDuringCall = h.store.latest(key)
            statusDuringCall = persistedDuringCall?.status
            PaymentCompleted(paymentId = "pay-qr-1", idempotencyKey = key)
        }

        val attempt = h.journal.executeTransfer(quote)

        assertThat(statusDuringCall).isEqualTo(PaymentAttemptStatus.EXECUTING)
        assertThat(persistedDuringCall).isNotNull()
        assertThat(persistedDuringCall!!.key).isEqualTo("key-1")
        assertThat(h.store.history.first().status).isEqualTo(PaymentAttemptStatus.EXECUTING)
        assertThat(h.gateway.keyCalls).isEqualTo(1)

        val executed = h.gateway.executions.single()
        assertThat(executed.key).isEqualTo(attempt.key)
        assertThat(executed.key).isEqualTo("key-1")
        assertThat(executed.prepared.payParameters).isEqualTo(quote.prepared.payParameters)
        assertThat(executed.prepared.payParameters.keys.toList())
            .isEqualTo(quote.prepared.payParameters.keys.toList())
        assertThat(executed.prepared.payParameters["provider"]).isEqualTo("transfer-legal")
        assertThat(executed.prepared.payParameters["paidByPhoto"]).isEqualTo("QR")
        assertThat(executed.prepared.sourceAccount).isEqualTo("acc-1")

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(attempt.paymentId).isEqualTo("pay-qr-1")
        assertThat(attempt.recipientLabel).isEqualTo("ООО Ромашка — Тест Банк")
        assertThat(attempt.recipientPhone).isEmpty()
        assertThat(attempt.provider).isEqualTo("transfer-legal")
        assertThat(attempt.amountMinor).isEqualTo(12_345L)
        assertThat(attempt.totalMinor).isEqualTo(12_345L)
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
    }

    @Test
    fun `executeTransfer legal QR unknown outcome persists UNKNOWN without retry`() = runTest {
        val h = harness()
        val order = LegalTransfer(
            amount = BigDecimal("250.00"),
            requisites = linkedMapOf(
                "addressee" to "ООО Ромашка",
                "nds" to "322",
                "comment" to "Оплата",
            ),
            fromQr = true,
            sourceAccount = "acc-1",
        )
        val quote = h.journal.prepareQr(order, "ООО Ромашка", "acc-1", "Дебетовая")
        h.gateway.executeHandler = { _, _ ->
            throw PaymentOutcomeUnknownException("key-1", RuntimeException("timeout"))
        }

        val attempt = h.journal.executeTransfer(quote)

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.UNKNOWN)
        assertThat(attempt.lastError).isEqualTo(PaymentJournal.UNKNOWN_OUTCOME_MESSAGE)
        assertThat(attempt.key).isEqualTo("key-1")
        assertThat(h.gateway.executions).hasSize(1)
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        assertThat(h.store.history.map { it.status }).containsExactly(
            PaymentAttemptStatus.EXECUTING,
            PaymentAttemptStatus.UNKNOWN,
        ).inOrder()
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
    }

    @Test
    fun `executeTransfer bill QR order persists and completes with its payParameters`() = runTest {
        val h = harness()
        val fields = linkedMapOf("account" to "123456", "comment" to "Оплата связи")
        val order = BillPayment(
            providerId = "provider-1",
            fields = fields,
            amount = BigDecimal("500.50"),
            sourceAccount = "acc-1",
        )
        val quote = h.journal.prepareQr(order, "Провайдер", "acc-1", "Дебетовая")
        h.gateway.executeHandler = { _, key ->
            PaymentCompleted(paymentId = "pay-bill-1", idempotencyKey = key)
        }

        val attempt = h.journal.executeTransfer(quote)

        assertThat(attempt.status).isEqualTo(PaymentAttemptStatus.COMPLETED)
        assertThat(attempt.paymentId).isEqualTo("pay-bill-1")
        assertThat(attempt.recipientLabel).isEqualTo("Провайдер")
        assertThat(attempt.recipientPhone).isEmpty()
        assertThat(attempt.provider).isEqualTo("provider-1")
        assertThat(attempt.amountMinor).isEqualTo(50_050L)
        assertThat(attempt.totalMinor).isEqualTo(50_050L)
        assertThat(attempt.key).isEqualTo("key-1")
        assertThat(h.gateway.keyCalls).isEqualTo(1)
        val executed = h.gateway.executions.single()
        assertThat(executed.key).isEqualTo("key-1")
        assertThat(executed.prepared.payParameters).isEqualTo(quote.prepared.payParameters)
        assertThat(executed.prepared.payParameters["provider"]).isEqualTo("provider-1")
        assertThat(executed.prepared.payParameters["providerFields"]).isEqualTo(fields)
        assertThat(h.store.latest("key-1")).isEqualTo(attempt)
    }
}

private fun defaultPrepared(order: SbpTransfer): PreparedPayment {
    val fields = linkedMapOf<String, Any?>(
        "pointerType" to "8276",
        "pointer" to order.phone,
        "maskedFIO" to "Мария И.",
        "pointerLinkId" to "link-1",
    )
    if (order.message.isNotEmpty()) fields["message"] = order.message
    val parameters = linkedMapOf<String, Any?>(
        "provider" to "p2p-anybank",
        "currency" to "RUB",
        "account" to order.sourceAccount,
        "moneyAmount" to Formats.wireAmount(order.amount),
        "providerFields" to fields,
        "isTransferStatus" to "false",
        "isUrgentTransfer" to "false",
        "cellularService" to "WiFi",
        "frontCamera" to "true",
    )
    val commission = Commission(
        value = Money(BigDecimal("10.00"), "RUB"),
        total = Money(order.amount.add(BigDecimal("10.00")), "RUB"),
    )
    return PreparedPayment(
        order = order,
        sourceAccount = order.sourceAccount ?: "acc-1",
        payParameters = parameters,
        commission = commission,
        recipient = order.recipient,
    )
}

private fun defaultOrderPrepared(order: PaymentOrder): PreparedPayment = when (order) {
    is SbpTransfer -> defaultPrepared(order)
    is LegalTransfer -> {
        val fields = LinkedHashMap<String, String>()
        for ((key, raw) in order.requisites) {
            val value = raw.trim()
            if (value.isNotEmpty()) fields[key] = value
        }
        if (!fields.containsKey("nds")) fields["nds"] = "322"
        val parameters = linkedMapOf<String, Any?>(
            "provider" to "transfer-legal",
            "currency" to "RUB",
            "account" to (order.sourceAccount ?: "acc-1"),
            "moneyAmount" to Formats.wireAmount(order.amount),
            "providerFields" to fields,
            "isTransferStatus" to "false",
            "isUrgentTransfer" to "false",
            "cellularService" to "WiFi",
            "frontCamera" to "true",
        )
        if (order.fromQr) parameters["paidByPhoto"] = "QR"
        PreparedPayment(
            order = order,
            sourceAccount = order.sourceAccount ?: "acc-1",
            payParameters = parameters,
            commission = Commission(
                value = Money(BigDecimal("0.00"), "RUB"),
                total = Money(order.amount, "RUB"),
            ),
            provider = Provider(id = "transfer-legal", name = "Юридическому лицу"),
        )
    }

    is BillPayment -> {
        val fields = LinkedHashMap(order.fields)
        val parameters = linkedMapOf<String, Any?>(
            "provider" to order.providerId,
            "currency" to "RUB",
            "account" to (order.sourceAccount ?: "acc-1"),
            "moneyAmount" to Formats.wireAmount(order.amount),
            "providerFields" to fields,
            "cellularService" to "WiFi",
            "frontCamera" to "true",
        )
        PreparedPayment(
            order = order,
            sourceAccount = order.sourceAccount ?: "acc-1",
            payParameters = parameters,
            commission = Commission(
                value = Money(BigDecimal("0.00"), "RUB"),
                total = Money(order.amount, "RUB"),
            ),
            provider = Provider(id = order.providerId, name = "Провайдер"),
        )
    }
}
