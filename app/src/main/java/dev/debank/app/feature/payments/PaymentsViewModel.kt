package dev.debank.app.feature.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentJournal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PaymentsUiState(
    val attempts: List<PaymentAttempt> = emptyList(),
    val attemptsLoaded: Boolean = false,
    val message: String? = null,
)

class PaymentsViewModel(
    private val journal: PaymentJournal,
    @Suppress("unused") private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(PaymentsUiState())
    val state: StateFlow<PaymentsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            journal.attempts
                .catch { error ->
                    if (error is CancellationException) throw error
                    _state.update { it.copy(attemptsLoaded = true) }
                }
                .collect { attempts ->
                    _state.update {
                        it.copy(
                            attempts = attempts,
                            attemptsLoaded = true,
                        )
                    }
                }
        }
    }

    fun setMessage(message: String?) {
        _state.update { it.copy(message = message) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeMessageIf(message: String) {
        _state.update { current ->
            if (current.message == message) current.copy(message = null) else current
        }
    }
}
