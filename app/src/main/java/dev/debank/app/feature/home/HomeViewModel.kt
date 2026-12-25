package dev.debank.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.OperationView
import dev.debank.app.data.OperationsRepository
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val accounts: List<AccountWithCards> = emptyList(),
    val recentOperations: List<OperationView> = emptyList(),
    val refreshing: Boolean = false,
    val error: String? = null,
    val lastUpdatedMs: Long? = null,
    val pendingAttempt: PaymentAttempt? = null,
)

class HomeViewModel(
    private val accountsRepository: AccountsRepository,
    private val operationsRepository: OperationsRepository,
    private val onSessionExpired: () -> Unit,
    private val paymentJournal: PaymentJournal? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var firstShowRequested = false
    private var sessionExpiredNotified = false
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            accountsRepository.observeAccountsWithCards()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { accounts ->
                    _state.update {
                        it.copy(
                            accounts = accounts,
                            lastUpdatedMs = accounts.maxOfOrNull { item -> item.account.updatedAt },
                        )
                    }
                }
        }
        viewModelScope.launch {
            val startMs = System.currentTimeMillis() - RECENT_WINDOW_MS
            operationsRepository.observeOperations(startMs, "")
                .map { it.take(RECENT_OPERATIONS_LIMIT) }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { recent ->
                    _state.update { it.copy(recentOperations = recent) }
                }
        }
        if (paymentJournal != null) {
            viewModelScope.launch {
                paymentJournal.attempts
                    .catch { e ->
                        if (e is CancellationException) throw e
                    }
                    .collect { attempts ->
                        val pending = attempts
                            .filter {
                                it.status == PaymentAttemptStatus.EXECUTING ||
                                    it.status == PaymentAttemptStatus.AWAITING_CONFIRMATION ||
                                    it.status == PaymentAttemptStatus.UNKNOWN
                            }
                            .maxByOrNull { it.updatedAtMs }
                        _state.update { it.copy(pendingAttempt = pending) }
                    }
            }
        }
    }

    /** Refreshes only the first time the screen is shown for this ViewModel instance. */
    fun refreshOnFirstShow() {
        if (firstShowRequested) return
        firstShowRequested = true
        refresh()
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        _state.update { it.copy(refreshing = true, error = null) }
        refreshJob = viewModelScope.launch {
            try {
                var errorMessage: String? = null
                var sessionExpired = false

                try {
                    accountsRepository.refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (ErrorMessages.isSessionExpired(e)) {
                        sessionExpired = true
                    } else {
                        errorMessage = ErrorMessages.userMessage(e)
                    }
                }

                if (!sessionExpired) {
                    try {
                        operationsRepository.refresh()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (ErrorMessages.isSessionExpired(e)) {
                            sessionExpired = true
                        } else if (errorMessage == null) {
                            errorMessage = ErrorMessages.userMessage(e)
                        }
                    }
                }

                if (sessionExpired) {
                    if (!sessionExpiredNotified) {
                        sessionExpiredNotified = true
                        onSessionExpired()
                    }
                } else {
                    val message = errorMessage
                    if (message != null) {
                        _state.update { it.copy(error = message) }
                    }
                }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private companion object {
        const val RECENT_WINDOW_MS = 90L * 86_400_000L
        const val RECENT_OPERATIONS_LIMIT = 3
    }
}
