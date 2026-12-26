package dev.debank.app.feature.qr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptKind
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.data.payments.TransferQuote
import dev.debank.app.feature.payments.SourceAccountOption
import dev.debank.app.feature.payments.TransferSummary
import dev.debank.app.feature.payments.formatMinorInput
import dev.debank.app.feature.payments.parseRubAmountInput
import dev.debank.app.util.ErrorMessages
import dev.debank.core.api.InvalidAmountException
import dev.debank.core.api.LEGAL_PROVIDER
import dev.debank.core.api.NoSourceAccountException
import dev.debank.core.api.ProviderFieldsInvalidException
import dev.debank.core.api.ProviderNotFoundException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.BillPayment
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.Money
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.Provider
import dev.debank.core.protocol.PaymentQr
import dev.debank.core.protocol.QrProtocol
import java.math.BigDecimal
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

enum class QrPaymentStep { SCAN, RESOLVING, CHOOSE_PROVIDER, FORM, CONFIRM, CODE, RESULT }

data class QrPaymentUiState(
    val step: QrPaymentStep = QrPaymentStep.SCAN,
    val qrText: String = "",
    val resolving: Boolean = false,
    val providers: List<Provider> = emptyList(),
    val selectedProvider: Provider? = null,
    val fields: List<QrFieldState> = emptyList(),
    val nds: String = UNSET_NDS,
    val sourceAccounts: List<SourceAccountOption> = emptyList(),
    val sourceAccountId: String = "",
    val resolvedAmount: Money? = null,
    val amountInput: String = "",
    val quoting: Boolean = false,
    val quote: TransferQuote? = null,
    val submitting: Boolean = false,
    val currentAttempt: PaymentAttempt? = null,
    val codeInput: String = "",
    val codeError: String? = null,
    val error: String? = null,
) {
    val busy: Boolean
        get() = resolving || quoting || submitting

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
                    recipientPhone = attempt.recipientPhone.orEmpty(),
                    provider = qrProviderSummary(
                        provider = attempt.provider.orEmpty(),
                        providerName = selectedProvider
                            ?.takeIf { it.id == attempt.provider }
                            ?.name.orEmpty(),
                    ),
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
                    .ifBlank { "Получатель" },
                recipientPhone = activeQuote.recipientPhone.orEmpty(),
                provider = qrProviderSummary(
                    provider = activeQuote.provider,
                    providerName = selectedProvider
                        ?.takeIf { it.id == activeQuote.provider }
                        ?.name.orEmpty(),
                ),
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
 * Drives the QR payment flow (GOST invoice or provider bill). All money movement goes
 * through [PaymentJournal]; this ViewModel never retries executeTransfer on its own.
 */
class QrPaymentViewModel(
    private val journal: PaymentJournal,
    private val accountsRepository: AccountsRepository,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(QrPaymentUiState())
    val state: StateFlow<QrPaymentUiState> = _state.asStateFlow()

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

    fun onQrText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val current = _state.value
        if (current.busy) return
        if (!QrProtocol.looksResolvableQr(trimmed)) {
            _state.update { it.copy(error = UNSUPPORTED_QR_MESSAGE) }
            return
        }
        _state.update {
            QrPaymentUiState(
                step = QrPaymentStep.RESOLVING,
                qrText = trimmed,
                resolving = true,
                sourceAccounts = it.sourceAccounts,
                sourceAccountId = defaultSourceAccountId(
                    options = it.sourceAccounts,
                    currentId = it.sourceAccountId,
                ),
            )
        }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                val resolution = journal.resolveQr(trimmed)
                val providers = resolution.providers
                when {
                    providers.isEmpty() -> _state.update { state ->
                        state.copy(
                            step = QrPaymentStep.SCAN,
                            resolving = false,
                            providers = emptyList(),
                            selectedProvider = null,
                            resolvedAmount = null,
                            error = UNSUPPORTED_QR_MESSAGE,
                        )
                    }

                    providers.size == 1 -> applySelectedProvider(providers.first(), resolution.amount)
                    else -> _state.update { state ->
                        state.copy(
                            step = QrPaymentStep.CHOOSE_PROVIDER,
                            resolving = false,
                            providers = providers,
                            selectedProvider = null,
                            resolvedAmount = resolution.amount,
                            error = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { state ->
                    state.copy(
                        step = QrPaymentStep.SCAN,
                        resolving = false,
                        providers = emptyList(),
                        selectedProvider = null,
                        error = mapFailure(e),
                    )
                }
            }
        }
    }

    fun selectProvider(provider: Provider) {
        val current = _state.value
        if (current.step != QrPaymentStep.CHOOSE_PROVIDER || current.busy) return
        if (current.providers.none { it.id == provider.id }) return
        applySelectedProvider(provider, current.resolvedAmount)
    }

    private fun applySelectedProvider(provider: Provider, resolvedAmount: Money?) {
        val current = _state.value
        val text = current.qrText
        val isGost = QrProtocol.isGostPaymentQr(text)
        if (provider.id == LEGAL_PROVIDER && !isGost) {
            _state.update {
                it.copy(
                    step = QrPaymentStep.SCAN,
                    resolving = false,
                    providers = emptyList(),
                    selectedProvider = null,
                    fields = emptyList(),
                    resolvedAmount = null,
                    amountInput = "",
                    quote = null,
                    error = UNSUPPORTED_QR_MESSAGE,
                )
            }
            return
        }
        val qr: PaymentQr? = if (isGost) {
            try {
                QrProtocol.parsePaymentQr(text)
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        step = QrPaymentStep.SCAN,
                        resolving = false,
                        providers = emptyList(),
                        selectedProvider = null,
                        fields = emptyList(),
                        resolvedAmount = null,
                        amountInput = "",
                        quote = null,
                        error = UNSUPPORTED_QR_MESSAGE,
                    )
                }
                return
            }
        } else {
            null
        }
        val legal = provider.id == LEGAL_PROVIDER
        val fields = buildQrFields(provider = provider, qr = qr, isLegal = legal)
        val nds = if (legal) {
            qr?.requisites?.get("nds")
                ?.takeIf { it == UNSET_NDS || it == INCLUDED_NDS }
                ?: UNSET_NDS
        } else {
            UNSET_NDS
        }
        val amountInput = qrAmountInput(qr?.amount, resolvedAmount)
        _state.update {
            it.copy(
                step = QrPaymentStep.FORM,
                resolving = false,
                selectedProvider = provider,
                fields = fields,
                nds = nds,
                resolvedAmount = resolvedAmount,
                amountInput = amountInput,
                quote = null,
                error = null,
            )
        }
    }

    fun onAmountChange(value: String) {
        val filtered = value.filter { ch ->
            ch.isDigit() || ch == ',' || ch == '.' || ch == ' ' || ch == '\u00A0' || ch == '\u202F'
        }.take(MAX_AMOUNT_LENGTH)
        _state.update { current ->
            if (current.busy) {
                current
            } else {
                current.copy(amountInput = filtered, error = null)
            }
        }
    }

    fun onFieldChange(id: String, value: String) {
        _state.update { current ->
            if (current.busy || current.step != QrPaymentStep.FORM) return@update current
            if (current.fields.none { it.id == id }) return@update current
            current.copy(
                fields = current.fields.map { field ->
                    if (field.id == id) {
                        field.copy(value = value.take(MAX_FIELD_LENGTH))
                    } else {
                        field
                    }
                },
                error = null,
            )
        }
    }

    fun selectNds(code: String) {
        if (code != UNSET_NDS && code != INCLUDED_NDS) return
        _state.update { current ->
            if (current.busy) current else current.copy(nds = code, error = null)
        }
    }

    fun selectSourceAccount(id: String) {
        _state.update { current ->
            if (current.busy) return@update current
            if (current.sourceAccounts.none { it.id == id }) return@update current
            current.copy(sourceAccountId = id, quote = null, error = null)
        }
    }

    fun requestQuote() {
        val current = _state.value
        if (current.step != QrPaymentStep.FORM || current.busy) return
        val provider = current.selectedProvider
        if (provider == null) {
            _state.update { it.copy(error = UNSUPPORTED_QR_MESSAGE) }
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
        val legal = isLegalProvider(provider)
        val values = qrFieldValues(
            fields = current.fields,
            isLegal = legal,
            nds = current.nds,
            hiddenDefaults = hiddenQrFieldDefaults(provider),
        )
        val problems = validateQrValues(provider, current.fields, values).toMutableList()
        val commentBlank = legal && values["comment"].isNullOrBlank()
        if (commentBlank) {
            val commentLabel = current.fields.firstOrNull { it.id == "comment" }?.label
                ?: "Назначение платежа"
            if (problems.none { it.startsWith("$commentLabel:") }) {
                problems += "$commentLabel: обязательное поле"
            }
        }
        if (problems.isNotEmpty()) {
            val details = problems.joinToString("; ")
            val errorText = if (commentBlank) {
                "Проверьте поля: $details. $COMMENT_HINT"
            } else {
                "Проверьте поля: $details"
            }
            _state.update { it.copy(error = errorText) }
            return
        }
        val order: PaymentOrder
        val label: String
        if (legal) {
            val requisites = LinkedHashMap(values)
            order = LegalTransfer(
                amount = amount,
                requisites = requisites,
                fromQr = true,
                sourceAccount = sourceAccount.id,
            )
            label = buildLegalOrderLabel(
                addressee = requisites["addressee"].orEmpty(),
                bankName = requisites["bankName"].orEmpty(),
                fallbackName = provider.name,
            )
        } else {
            order = BillPayment(
                providerId = provider.id,
                fields = values,
                amount = amount,
                group = "",
                sourceAccount = sourceAccount.id,
            )
            label = provider.name.ifBlank { provider.id }
        }
        _state.update { it.copy(quoting = true, quote = null, error = null) }
        quoteJob?.cancel()
        quoteJob = viewModelScope.launch {
            try {
                val prepared = journal.prepareQr(
                    order = order,
                    label = label,
                    sourceAccountId = sourceAccount.id,
                    sourceAccountName = sourceAccount.name,
                )
                _state.update {
                    it.copy(
                        quoting = false,
                        quote = prepared,
                        step = QrPaymentStep.CONFIRM,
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
                val attempt = journal.executeTransfer(quote, kind = PaymentAttemptKind.QR)
                val nextStep = when (attempt.status) {
                    PaymentAttemptStatus.AWAITING_CONFIRMATION -> QrPaymentStep.CODE
                    PaymentAttemptStatus.COMPLETED,
                    PaymentAttemptStatus.FAILED,
                    PaymentAttemptStatus.UNKNOWN,
                    PaymentAttemptStatus.EXECUTING -> QrPaymentStep.RESULT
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
                    candidate.recipientLabel == quote.recipientLabel &&
                        candidate.amountMinor == quote.amountMinor &&
                        candidate.sourceAccountId == quote.sourceAccountId &&
                        candidate.provider == quote.provider
                }
                val errorMessage = mapFailure(e)
                if (matching != null) {
                    val nextStep = when (matching.status) {
                        PaymentAttemptStatus.AWAITING_CONFIRMATION ->
                            if (matching.confirmAttemptsUsed < PaymentJournal.MAX_CONFIRM_ATTEMPTS) {
                                QrPaymentStep.CODE
                            } else {
                                QrPaymentStep.RESULT
                            }

                        else -> QrPaymentStep.RESULT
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

    fun submitCode() {
        val current = _state.value
        if (current.step != QrPaymentStep.CODE) return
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
        if (current.step != QrPaymentStep.CODE && current.step != QrPaymentStep.RESULT) return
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
                    QrPaymentStep.CODE
                } else {
                    QrPaymentStep.RESULT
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

    /**
     * Restores a persisted QR attempt for CODE/RESULT review. Never executes or
     * retries the payment; the idempotency key stays untouched in [PaymentAttempt].
     */
    fun resume(attempt: PaymentAttempt) {
        val current = _state.value
        if (current.busy) return
        val nextStep = if (
            attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION &&
            attempt.confirmAttemptsUsed < PaymentJournal.MAX_CONFIRM_ATTEMPTS
        ) {
            QrPaymentStep.CODE
        } else {
            QrPaymentStep.RESULT
        }
        _state.update { state ->
            state.copy(
                step = nextStep,
                currentAttempt = attempt,
                quote = null,
                amountInput = formatMinorInput(attempt.amountMinor),
                sourceAccountId = attempt.sourceAccountId.ifBlank { state.sourceAccountId },
                selectedProvider = state.selectedProvider
                    ?.takeIf { it.id == attempt.provider }
                    ?: state.providers.firstOrNull { it.id == attempt.provider },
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
        if (current.busy) return
        when (current.step) {
            QrPaymentStep.SCAN,
            QrPaymentStep.RESOLVING,
            QrPaymentStep.CODE,
            QrPaymentStep.RESULT -> Unit

            QrPaymentStep.CHOOSE_PROVIDER -> _state.update {
                it.copy(
                    step = QrPaymentStep.SCAN,
                    qrText = "",
                    providers = emptyList(),
                    selectedProvider = null,
                    fields = emptyList(),
                    resolvedAmount = null,
                    amountInput = "",
                    quote = null,
                    error = null,
                )
            }

            QrPaymentStep.FORM -> {
                val hasChoice = current.providers.size > 1
                _state.update {
                    if (hasChoice) {
                        it.copy(
                            step = QrPaymentStep.CHOOSE_PROVIDER,
                            selectedProvider = null,
                            fields = emptyList(),
                            nds = UNSET_NDS,
                            amountInput = "",
                            quote = null,
                            error = null,
                        )
                    } else {
                        it.copy(
                            step = QrPaymentStep.SCAN,
                            qrText = "",
                            providers = emptyList(),
                            selectedProvider = null,
                            fields = emptyList(),
                            nds = UNSET_NDS,
                            resolvedAmount = null,
                            amountInput = "",
                            quote = null,
                            error = null,
                        )
                    }
                }
            }

            QrPaymentStep.CONFIRM -> _state.update {
                it.copy(step = QrPaymentStep.FORM, quote = null, error = null)
            }
        }
    }

    fun reset() {
        val current = _state.value
        if (current.busy) return
        resolveJob?.cancel()
        quoteJob?.cancel()
        _state.value = QrPaymentUiState(
            step = QrPaymentStep.SCAN,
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
                        step = QrPaymentStep.CODE,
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
                    step = QrPaymentStep.RESULT,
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
            is ProviderFieldsInvalidException -> "Проверьте заполненные поля."
            is ProviderNotFoundException -> "Платёж недоступен для этого QR."
            is NoSourceAccountException -> "Выберите счёт списания"
            is ValidationException -> ErrorMessages.userMessage(error)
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
            "Попытки ввода кода исчерпаны. Проверьте статус платежа."
        const val MAX_AMOUNT_LENGTH = 24
        const val MAX_FIELD_LENGTH = 512
        const val MAX_CODE_FALLBACK_LENGTH = 8
    }
}
