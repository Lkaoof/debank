package dev.debank.app.feature.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.data.payments.TransferQuote
import dev.debank.app.util.ErrorMessages
import dev.debank.core.api.AmbiguousRecipientException
import dev.debank.core.api.InvalidAmountException
import dev.debank.core.api.NoSourceAccountException
import dev.debank.core.api.RecipientNotFoundException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.Recipient
import dev.debank.core.protocol.Formats
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TransferStep { PHONE, RECIPIENT, AMOUNT, CONFIRM, CODE, RESULT }

data class SourceAccountOption(
    val id: String,
    val name: String,
    val balanceMinor: Long,
    val isCredit: Boolean,
)

data class TransferUiState(
    val step: TransferStep = TransferStep.PHONE,
    val phoneInput: String = "",
    val resolving: Boolean = false,
    val recipients: List<Recipient> = emptyList(),
    val selectedRecipient: Recipient? = null,
    val sourceAccounts: List<SourceAccountOption> = emptyList(),
    val sourceAccountId: String = "",
    val amountInput: String = "",
    val message: String = "",
    val quoting: Boolean = false,
    val quote: TransferQuote? = null,
    val submitting: Boolean = false,
    val currentAttempt: PaymentAttempt? = null,
    val codeInput: String = "",
    val codeError: String? = null,
    val error: String? = null,
) {
    val attemptsRemaining: Int
        get() = (PaymentJournal.MAX_CONFIRM_ATTEMPTS - (currentAttempt?.confirmAttemptsUsed ?: 0))
            .coerceAtLeast(0)

    val codeAttemptsExhausted: Boolean
        get() = currentAttempt != null && attemptsRemaining <= 0

    val summary: TransferSummary?
        get() {
            val attempt = currentAttempt
            if (attempt != null) {
                return TransferSummary(
                    recipientLabel = attempt.recipientLabel.orEmpty()
                        .ifBlank { "Получатель" },
                    recipientPhone = attempt.recipientPhone.orEmpty().ifBlank { phoneInput },
                    provider = attempt.provider.orEmpty(),
                    sourceAccountName = attempt.sourceAccountName.orEmpty().ifBlank {
                        sourceAccounts.firstOrNull { it.id == attempt.sourceAccountId }?.name.orEmpty()
                    },
                    amountMinor = attempt.amountMinor,
                    commissionMinor = attempt.commissionMinor,
                    totalMinor = attempt.totalMinor,
                    currency = attempt.currency.orEmpty().ifBlank { "RUB" },
                )
            }
            val activeQuote = quote ?: return null
            return TransferSummary(
                recipientLabel = activeQuote.recipientLabel.orEmpty()
                    .ifBlank { selectedRecipient?.maskedName.orEmpty() }
                    .ifBlank { "Получатель" },
                recipientPhone = activeQuote.recipientPhone.orEmpty()
                    .ifBlank { selectedRecipient?.phone.orEmpty() }
                    .ifBlank { phoneInput },
                provider = activeQuote.provider.orEmpty(),
                sourceAccountName = activeQuote.sourceAccountName.orEmpty().ifBlank {
                    sourceAccounts.firstOrNull { it.id == activeQuote.sourceAccountId }?.name.orEmpty()
                },
                amountMinor = activeQuote.amountMinor,
                commissionMinor = activeQuote.commissionMinor,
                totalMinor = activeQuote.totalMinor,
                currency = activeQuote.currency.orEmpty().ifBlank { "RUB" },
            )
        }
}

/**
 * Drives the transfer-by-phone flow. Payment execution and confirmation go through
 * [PaymentJournal], which persists attempts before calling the bank; this ViewModel
 * never retries [PaymentJournal.executeTransfer] on its own.
 */
class TransferViewModel(
    private val journal: PaymentJournal,
    private val accountsRepository: AccountsRepository,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(TransferUiState())
    val state: StateFlow<TransferUiState> = _state.asStateFlow()

    private val submitGate = AtomicBoolean(false)
    private var sessionExpiredNotified = false
    private var resolveJob: Job? = null
    private var quoteJob: Job? = null
    private var submitJob: Job? = null

    init {
        viewModelScope.launch {
            accountsRepository.observeAccountsWithCards()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { items ->
                    val options = items.mapNotNull { item ->
                        val account = item.account
                        val currency = account.currency.trim().uppercase(Locale.ROOT)
                        if (currency != "RUB" && currency != "RUR") return@mapNotNull null
                        val type = account.accountType.trim()
                        val isCredit = type.equals("Credit", ignoreCase = true)
                        val isCurrent = type.equals("Current", ignoreCase = true)
                        if (!isCurrent && !isCredit) return@mapNotNull null
                        val balance = account.balanceMinor ?: 0L
                        if (!isCredit && balance <= 0L) return@mapNotNull null
                        SourceAccountOption(
                            id = account.id,
                            name = account.name,
                            balanceMinor = balance,
                            isCredit = isCredit,
                        )
                    }
                    _state.update { current ->
                        current.copy(
                            sourceAccounts = options,
                            sourceAccountId = defaultSourceAccountId(
                                options = options,
                                currentId = current.sourceAccountId,
                            ),
                        )
                    }
                }
        }
    }

    fun onPhoneChange(value: String) {
        val filtered = value.filter { ch ->
            ch.isDigit() || ch == '+' || ch == ' ' || ch == '-' || ch == '(' || ch == ')'
        }.take(MAX_PHONE_LENGTH)
        _state.update { current ->
            if (current.resolving || current.quoting || current.submitting) {
                current
            } else {
                current.copy(phoneInput = filtered, error = null)
            }
        }
    }

    fun onAmountChange(value: String) {
        val filtered = value.filter { ch ->
            ch.isDigit() || ch == ',' || ch == '.' || ch == ' ' || ch == '\u00A0' || ch == '\u202F'
        }.take(MAX_AMOUNT_LENGTH)
        _state.update { current ->
            if (current.resolving || current.quoting || current.submitting) {
                current
            } else {
                current.copy(amountInput = filtered, error = null)
            }
        }
    }

    fun onMessageChange(value: String) {
        _state.update { current ->
            if (current.resolving || current.quoting || current.submitting) {
                current
            } else {
                current.copy(message = value.take(MAX_MESSAGE_LENGTH), error = null)
            }
        }
    }

    fun onCodeChange(value: String) {
        _state.update { current ->
            if (current.submitting || current.codeAttemptsExhausted) return@update current
            val maxLength = current.currentAttempt?.pendingCodeLength
                ?.takeIf { it > 0 }
                ?: MAX_CODE_FALLBACK_LENGTH
            val filtered = value.filter { it.isDigit() }.take(maxLength)
            current.copy(codeInput = filtered, codeError = null)
        }
    }

    fun selectSourceAccount(id: String) {
        _state.update { current ->
            if (current.resolving || current.quoting || current.submitting) return@update current
            if (current.sourceAccounts.none { it.id == id }) return@update current
            current.copy(sourceAccountId = id, quote = null, error = null)
        }
    }

    fun submitPhone() {
        val current = _state.value
        if (current.resolving || current.quoting || current.submitting) return
        val normalized = try {
            Formats.normalizePhone(current.phoneInput)
        } catch (e: ValidationException) {
            _state.update { it.copy(error = ErrorMessages.userMessage(e)) }
            return
        }
        _state.update {
            it.copy(
                phoneInput = normalized,
                resolving = true,
                recipients = emptyList(),
                selectedRecipient = null,
                amountInput = "",
                message = "",
                quote = null,
                error = null,
            )
        }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                val found = journal.resolveRecipients(normalized)
                when {
                    found.isEmpty() -> _state.update {
                        it.copy(
                            resolving = false,
                            recipients = emptyList(),
                            selectedRecipient = null,
                            error = "Получатель не найден",
                        )
                    }

                    found.size == 1 -> _state.update {
                        it.copy(
                            resolving = false,
                            recipients = found,
                            selectedRecipient = found.first(),
                            step = TransferStep.AMOUNT,
                            error = null,
                        )
                    }

                    else -> _state.update {
                        it.copy(
                            resolving = false,
                            recipients = found,
                            selectedRecipient = null,
                            step = TransferStep.RECIPIENT,
                            error = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(resolving = false, error = mapFailure(e)) }
            }
        }
    }

    fun selectRecipient(recipient: Recipient) {
        _state.update { current ->
            if (current.step != TransferStep.RECIPIENT ||
                current.resolving ||
                current.quoting ||
                current.submitting
            ) {
                current
            } else {
                current.copy(selectedRecipient = recipient, error = null)
            }
        }
    }

    fun confirmRecipient() {
        val current = _state.value
        if (current.step != TransferStep.RECIPIENT ||
            current.selectedRecipient == null ||
            current.resolving ||
            current.quoting ||
            current.submitting
        ) {
            return
        }
        _state.update {
            it.copy(step = TransferStep.AMOUNT, quote = null, error = null)
        }
    }

    fun requestQuote() {
        val current = _state.value
        if (current.step != TransferStep.AMOUNT ||
            current.quoting ||
            current.submitting ||
            current.resolving
        ) {
            return
        }
        val recipient = current.selectedRecipient
        if (recipient == null) {
            _state.update { it.copy(error = "Выберите получателя") }
            return
        }
        val amount = parseRubAmountInput(current.amountInput)
        if (amount == null) {
            _state.update {
                it.copy(
                    error = "Проверьте сумму: укажите положительное число, не более двух знаков после запятой.",
                )
            }
            return
        }
        val sourceAccount = current.sourceAccounts.firstOrNull { it.id == current.sourceAccountId }
        if (current.sourceAccountId.isBlank() || sourceAccount == null) {
            _state.update { it.copy(error = "Выберите счёт списания") }
            return
        }
        val rawPhone = current.phoneInput.ifBlank { recipient.phone }
        val normalizedPhone = try {
            Formats.normalizePhone(rawPhone)
        } catch (e: ValidationException) {
            _state.update { it.copy(error = ErrorMessages.userMessage(e)) }
            return
        }
        val message = current.message.trim()
        _state.update { it.copy(quoting = true, quote = null, error = null) }
        quoteJob?.cancel()
        quoteJob = viewModelScope.launch {
            try {
                val prepared = journal.prepareTransfer(
                    phone = normalizedPhone,
                    recipient = recipient,
                    amount = amount,
                    sourceAccountId = sourceAccount.id,
                    sourceAccountName = sourceAccount.name,
                    message = message,
                )
                _state.update {
                    it.copy(
                        quoting = false,
                        quote = prepared,
                        step = TransferStep.CONFIRM,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(quoting = false, quote = null, error = mapFailure(e))
                }
            }
        }
    }

    fun confirmPayment() {
        val quote = _state.value.quote ?: return
        confirmPayment(quote)
    }

    fun confirmPayment(quote: TransferQuote) {
        val current = _state.value
        if (current.currentAttempt != null) return
        if (!tryBeginSubmit()) return
        _state.update { it.copy(submitting = true, error = null) }
        submitJob?.cancel()
        submitJob = viewModelScope.launch {
            try {
                val attempt = journal.executeTransfer(quote)
                val nextStep = when (attempt.status) {
                    PaymentAttemptStatus.AWAITING_CONFIRMATION -> TransferStep.CODE
                    PaymentAttemptStatus.COMPLETED,
                    PaymentAttemptStatus.FAILED,
                    PaymentAttemptStatus.UNKNOWN,
                    PaymentAttemptStatus.EXECUTING -> TransferStep.RESULT
                }
                _state.update { state ->
                    state.copy(
                        submitting = false,
                        currentAttempt = attempt,
                        quote = null,
                        step = nextStep,
                        codeInput = "",
                        codeError = null,
                        error = null,
                    )
                }
                submitGate.set(false)
            } catch (e: CancellationException) {
                _state.update { it.copy(submitting = false) }
                submitGate.set(false)
                throw e
            } catch (e: Exception) {
                // If anything escaped after the journal persisted an attempt, never leave
                // the confirm screen re-submittable with a fresh idempotency key.
                val persisted = try {
                    journal.latestAttempt()
                } catch (_: Throwable) {
                    null
                }
                val matching = persisted?.takeIf { candidate ->
                    candidate.recipientPhone == quote.recipientPhone &&
                        candidate.amountMinor == quote.amountMinor &&
                        candidate.sourceAccountId == quote.sourceAccountId &&
                        candidate.provider == quote.provider
                }
                val errorMessage = mapFailure(e)
                if (matching != null) {
                    val nextStep = when (matching.status) {
                        PaymentAttemptStatus.AWAITING_CONFIRMATION ->
                            if (matching.confirmAttemptsUsed < PaymentJournal.MAX_CONFIRM_ATTEMPTS) {
                                TransferStep.CODE
                            } else {
                                TransferStep.RESULT
                            }

                        else -> TransferStep.RESULT
                    }
                    _state.update {
                        it.copy(
                            submitting = false,
                            currentAttempt = matching,
                            quote = null,
                            step = nextStep,
                            codeInput = "",
                            codeError = null,
                            error = errorMessage,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            submitting = false,
                            quote = if (ErrorMessages.isSessionExpired(e)) null else it.quote,
                            error = errorMessage,
                        )
                    }
                }
                submitGate.set(false)
            }
        }
    }

    fun submitCode() {
        val current = _state.value
        if (current.step != TransferStep.CODE) return
        val attempt = current.currentAttempt ?: return
        if (current.codeAttemptsExhausted) {
            _state.update { it.copy(codeError = CODE_EXHAUSTED_MESSAGE) }
            return
        }
        val code = current.codeInput.trim()
        if (code.isEmpty()) {
            _state.update { it.copy(codeError = "Введите код подтверждения") }
            return
        }
        if (!tryBeginSubmit()) return
        _state.update {
            it.copy(submitting = true, codeInput = "", error = null, codeError = null)
        }
        submitJob?.cancel()
        submitJob = viewModelScope.launch {
            try {
                val updated = journal.confirmCode(attempt.key, code)
                applyConfirmResult(updated)
                submitGate.set(false)
            } catch (e: CancellationException) {
                _state.update { it.copy(submitting = false, codeInput = "") }
                submitGate.set(false)
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(submitting = false, codeInput = "", error = mapFailure(e))
                }
                submitGate.set(false)
            }
        }
    }

    fun verifyStatus() {
        val current = _state.value
        val attempt = current.currentAttempt ?: return
        if (current.step != TransferStep.CODE && current.step != TransferStep.RESULT) return
        if (!tryBeginSubmit()) return
        _state.update { it.copy(submitting = true, error = null) }
        submitJob?.cancel()
        submitJob = viewModelScope.launch {
            try {
                val updated = journal.verifyStatus(attempt.key)
                val nextStep = if (
                    updated.status == PaymentAttemptStatus.AWAITING_CONFIRMATION &&
                    updated.confirmAttemptsUsed < PaymentJournal.MAX_CONFIRM_ATTEMPTS
                ) {
                    TransferStep.CODE
                } else {
                    TransferStep.RESULT
                }
                _state.update { state ->
                    state.copy(
                        submitting = false,
                        currentAttempt = updated,
                        step = nextStep,
                        codeInput = "",
                        codeError = null,
                        error = null,
                    )
                }
                submitGate.set(false)
            } catch (e: CancellationException) {
                _state.update { it.copy(submitting = false) }
                submitGate.set(false)
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(submitting = false, error = mapFailure(e)) }
                submitGate.set(false)
            }
        }
    }

    fun resume(attempt: PaymentAttempt) {
        val current = _state.value
        if (current.resolving || current.quoting || current.submitting) return
        val nextStep = if (
            attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION &&
            attempt.confirmAttemptsUsed < PaymentJournal.MAX_CONFIRM_ATTEMPTS
        ) {
            TransferStep.CODE
        } else {
            TransferStep.RESULT
        }
        _state.update { state ->
            state.copy(
                step = nextStep,
                currentAttempt = attempt,
                quote = null,
                phoneInput = attempt.recipientPhone.orEmpty().ifBlank { state.phoneInput },
                sourceAccountId = attempt.sourceAccountId.orEmpty().ifBlank { state.sourceAccountId },
                amountInput = formatMinorInput(attempt.amountMinor),
                message = "",
                recipients = emptyList(),
                selectedRecipient = null,
                resolving = false,
                quoting = false,
                submitting = false,
                codeInput = "",
                codeError = null,
                error = null,
            )
        }
    }

    fun back() {
        val current = _state.value
        if (current.resolving || current.quoting || current.submitting) return
        when (current.step) {
            TransferStep.PHONE,
            TransferStep.CODE,
            TransferStep.RESULT -> Unit

            TransferStep.RECIPIENT -> _state.update {
                it.copy(
                    step = TransferStep.PHONE,
                    recipients = emptyList(),
                    selectedRecipient = null,
                    amountInput = "",
                    message = "",
                    quote = null,
                    error = null,
                )
            }

            TransferStep.AMOUNT -> _state.update {
                val previous = if (it.recipients.size > 1) {
                    TransferStep.RECIPIENT
                } else {
                    TransferStep.PHONE
                }
                val goingToPhone = previous == TransferStep.PHONE
                it.copy(
                    step = previous,
                    quote = null,
                    recipients = if (goingToPhone) emptyList() else it.recipients,
                    selectedRecipient = if (goingToPhone) null else it.selectedRecipient,
                    amountInput = if (goingToPhone) "" else it.amountInput,
                    message = if (goingToPhone) "" else it.message,
                    error = null,
                )
            }

            TransferStep.CONFIRM -> _state.update {
                it.copy(step = TransferStep.AMOUNT, quote = null, error = null)
            }
        }
    }

    fun cancel() {
        reset()
    }

    fun reset() {
        val current = _state.value
        if (current.resolving || current.quoting || current.submitting) return
        resolveJob?.cancel()
        quoteJob?.cancel()
        _state.value = TransferUiState(
            step = TransferStep.PHONE,
            sourceAccounts = current.sourceAccounts,
            sourceAccountId = defaultSourceAccountId(
                options = current.sourceAccounts,
                currentId = current.sourceAccountId,
            ),
        )
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }

    fun clearCodeError() {
        _state.update { it.copy(codeError = null) }
    }

    private fun applyConfirmResult(updated: PaymentAttempt) {
        _state.update { state ->
            when (updated.status) {
                PaymentAttemptStatus.AWAITING_CONFIRMATION -> {
                    val lastError = updated.lastError.orEmpty().trim()
                    val exhausted = updated.confirmAttemptsUsed >= PaymentJournal.MAX_CONFIRM_ATTEMPTS
                    val codeError = when {
                        exhausted -> CODE_EXHAUSTED_MESSAGE
                        lastError.isNotEmpty() -> lastError
                        else -> null
                    }
                    state.copy(
                        submitting = false,
                        currentAttempt = updated,
                        step = TransferStep.CODE,
                        codeInput = "",
                        codeError = codeError,
                        error = null,
                    )
                }

                PaymentAttemptStatus.COMPLETED,
                PaymentAttemptStatus.FAILED,
                PaymentAttemptStatus.UNKNOWN,
                PaymentAttemptStatus.EXECUTING -> state.copy(
                    submitting = false,
                    currentAttempt = updated,
                    step = TransferStep.RESULT,
                    codeInput = "",
                    codeError = null,
                    error = null,
                )
            }
        }
    }

    private fun tryBeginSubmit(): Boolean {
        if (!submitGate.compareAndSet(false, true)) return false
        val current = _state.value
        if (current.submitting || current.resolving || current.quoting) {
            submitGate.set(false)
            return false
        }
        return true
    }

    private fun mapFailure(error: Throwable): String {
        if (ErrorMessages.isSessionExpired(error)) {
            if (!sessionExpiredNotified) {
                sessionExpiredNotified = true
                onSessionExpired()
            }
            return SESSION_EXPIRED_MESSAGE
        }
        return when (error) {
            is InvalidAmountException -> ErrorMessages.userMessage(error)
            is RecipientNotFoundException -> "Получатель не найден"
            is AmbiguousRecipientException ->
                "Получатель найден в нескольких банках. Выберите банк получателя."
            is NoSourceAccountException -> "Выберите счёт списания"
            else -> ErrorMessages.userMessage(error)
        }
    }

    private fun defaultSourceAccountId(
        options: List<SourceAccountOption>,
        currentId: String,
    ): String {
        if (currentId.isNotBlank() && options.any { it.id == currentId }) return currentId
        return options.firstOrNull { !it.isCredit && it.balanceMinor > 0L }?.id
            ?: options.firstOrNull()?.id
            ?: ""
    }

    private companion object {
        const val SESSION_EXPIRED_MESSAGE = "Сессия истекла. Войдите снова."
        const val CODE_EXHAUSTED_MESSAGE =
            "Попытки ввода кода исчерпаны. Проверьте статус перевода."
        const val MAX_PHONE_LENGTH = 20
        const val MAX_AMOUNT_LENGTH = 24
        const val MAX_MESSAGE_LENGTH = 200
        const val MAX_CODE_FALLBACK_LENGTH = 8
    }
}
