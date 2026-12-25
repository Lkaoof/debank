package dev.debank.app.feature.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.data.receipts.ReceiptStore
import dev.debank.app.util.ErrorMessages
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReceiptUiState(
    val paymentId: String,
    val file: File? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

data class PaymentsUiState(
    val attempts: List<PaymentAttempt> = emptyList(),
    val receipt: ReceiptUiState? = null,
    val message: String? = null,
)

class PaymentsViewModel(
    private val journal: PaymentJournal,
    private val receiptStore: ReceiptStore,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(PaymentsUiState())
    val state: StateFlow<PaymentsUiState> = _state.asStateFlow()

    private var receiptJob: Job? = null
    private var sessionExpiredNotified = false

    init {
        viewModelScope.launch {
            journal.attempts
                .catch { error ->
                    if (error is CancellationException) throw error
                }
                .collect { attempts ->
                    _state.update { it.copy(attempts = attempts) }
                }
        }
    }

    fun requestReceipt(paymentId: String) {
        if (paymentId.isBlank()) return
        receiptJob?.cancel()
        _state.update {
            it.copy(
                receipt = ReceiptUiState(paymentId = paymentId, loading = true),
                message = null,
            )
        }
        receiptJob = viewModelScope.launch {
            try {
                val file = receiptStore.pdfFile(paymentId)
                _state.update { current ->
                    if (current.receipt?.paymentId != paymentId) {
                        current
                    } else {
                        current.copy(
                            receipt = ReceiptUiState(
                                paymentId = paymentId,
                                file = file,
                                loading = false,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val sessionExpired = ErrorMessages.isSessionExpired(e)
                if (sessionExpired && !sessionExpiredNotified) {
                    sessionExpiredNotified = true
                    onSessionExpired()
                }
                val message = if (sessionExpired) {
                    "Сессия истекла. Войдите снова."
                } else {
                    "Не удалось загрузить чек."
                }
                _state.update { current ->
                    if (current.receipt?.paymentId != paymentId) {
                        current
                    } else {
                        current.copy(
                            receipt = ReceiptUiState(
                                paymentId = paymentId,
                                loading = false,
                                error = message,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun dismissReceipt() {
        receiptJob?.cancel()
        _state.update { it.copy(receipt = null) }
    }

    fun setMessage(message: String?) {
        _state.update { it.copy(message = message) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
