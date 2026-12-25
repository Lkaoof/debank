package dev.debank.app.feature.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.OperationView
import dev.debank.app.data.OperationsRepository
import dev.debank.app.data.documents.BankDocumentsRepository
import dev.debank.app.data.documents.PdfFileCache
import dev.debank.app.util.ErrorMessages
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PaymentsExtrasUiState(
    val transfers: List<OperationView> = emptyList(),
    val accounts: List<AccountWithCards> = emptyList(),
    val bankDocuments: List<BankDocument> = emptyList(),
    val statements: List<AccountStatement> = emptyList(),
    val docsLoading: Boolean = false,
    val docsLoaded: Boolean = false,
    val docsError: String? = null,
    val statementsError: String? = null,
    val transfersRefreshing: Boolean = false,
    val transfersError: String? = null,
    val selectedTransfer: OperationView? = null,
    val pdf: PdfDownloadUiState? = null,
    val message: String? = null,
)

data class PdfDownloadUiState(
    val title: String,
    val file: File? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

class PaymentsExtrasViewModel(
    private val operationsRepository: OperationsRepository,
    private val accountsRepository: AccountsRepository,
    private val documentsRepository: BankDocumentsRepository,
    private val pdfCache: PdfFileCache,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(PaymentsExtrasUiState())
    val state: StateFlow<PaymentsExtrasUiState> = _state.asStateFlow()

    private var sessionExpiredNotified = false
    private var transfersJob: Job? = null
    private var pdfJob: Job? = null

    init {
        viewModelScope.launch {
            val startMs = System.currentTimeMillis() - HISTORY_WINDOW_MS
            operationsRepository.observeOperations(startMs, "")
                .catch { error ->
                    if (error is CancellationException) throw error
                }
                .collect { operations ->
                    _state.update {
                        it.copy(
                            transfers = operations.filter(::isTransferOperation),
                            selectedTransfer = it.selectedTransfer?.let { selected ->
                                operations.firstOrNull { op -> op.id == selected.id } ?: selected
                            },
                        )
                    }
                }
        }
        viewModelScope.launch {
            accountsRepository.observeAccountsWithCards()
                .catch { error ->
                    if (error is CancellationException) throw error
                }
                .collect { accounts ->
                    _state.update { it.copy(accounts = accounts) }
                }
        }
    }

    fun refreshTransfers() {
        if (transfersJob?.isActive == true) return
        _state.update { it.copy(transfersRefreshing = true, transfersError = null) }
        transfersJob = viewModelScope.launch {
            try {
                operationsRepository.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e) { message ->
                    _state.update { it.copy(transfersError = message) }
                }
            } finally {
                _state.update { it.copy(transfersRefreshing = false) }
            }
        }
    }

    fun loadDocuments() {
        if (_state.value.docsLoading) return
        _state.update {
            it.copy(
                docsLoading = true,
                docsLoaded = true,
                docsError = null,
                statementsError = null,
            )
        }
        viewModelScope.launch {
            var bankDocs = emptyList<BankDocument>()
            var docsError: String? = null
            var docsSessionExpired = false
            try {
                bankDocs = documentsRepository.bankDocuments()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ErrorMessages.isSessionExpired(e)) {
                    notifySessionExpired()
                    docsSessionExpired = true
                    docsError = "Сессия истекла. Войдите снова."
                } else {
                    docsError = ErrorMessages.userMessage(e)
                }
            }

            val statements = mutableListOf<AccountStatement>()
            var statementsError: String? = null
            if (!docsSessionExpired) {
                val accountIds = _state.value.accounts.map { it.account.id }.filter { it.isNotBlank() }
                if (accountIds.isEmpty()) {
                    statementsError = "Счета ещё не загружены. Обновите Главную."
                } else {
                    val dateFrom = System.currentTimeMillis() - DOCUMENTS_WINDOW_MS
                    for (accountId in accountIds) {
                        try {
                            statements += documentsRepository.statements(listOf(accountId), dateFrom)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (ErrorMessages.isSessionExpired(e)) {
                                notifySessionExpired()
                                statementsError = "Сессия истекла. Войдите снова."
                                break
                            }
                            if (statementsError == null) {
                                statementsError = ErrorMessages.userMessage(e)
                            }
                        }
                    }
                }
            }

            _state.update {
                it.copy(
                    bankDocuments = bankDocs,
                    statements = statements,
                    docsLoading = false,
                    docsError = docsError,
                    statementsError = statementsError,
                )
            }
        }
    }

    fun selectTransfer(operation: OperationView) {
        _state.update { it.copy(selectedTransfer = operation) }
    }

    fun closeTransfer() {
        _state.update { it.copy(selectedTransfer = null) }
    }

    fun downloadOperationReceipt(operation: OperationView) {
        val paymentId = operationPaymentId(operation)
        if (paymentId.isEmpty()) {
            showPdfError("Чек", "В операции нет идентификатора платежа для запроса чека.")
            return
        }
        val title = "Чек"
        val key = pdfCacheKey("receipt", paymentId)
        startPdfDownload(title, key) {
            documentsRepository.receiptPdf(paymentId)
        }
    }

    fun downloadBankDocument(document: BankDocument) {
        val documentId = document.id.trim()
        if (documentId.isEmpty()) {
            showPdfError("Документ", "У документа нет идентификатора для загрузки.")
            return
        }
        val title = document.title.ifBlank { "Документ" }
        startPdfDownload(title, pdfCacheKey("bankdoc", documentId)) {
            documentsRepository.bankDocumentPdf(documentId)
        }
    }

    fun downloadStatement(statement: AccountStatement) {
        val accountId = statement.accountId.trim()
        val statementId = statement.id.trim()
        if (accountId.isEmpty() || statementId.isEmpty()) {
            showPdfError("Выписка", "Недостаточно данных для загрузки выписки.")
            return
        }
        val title = statement.title.ifBlank { "Выписка по счёту" }
        startPdfDownload(title, pdfCacheKey("statement", accountId, statementId)) {
            documentsRepository.statementPdf(accountId, statementId)
        }
    }

    fun dismissPdf() {
        pdfJob?.cancel()
        _state.update { it.copy(pdf = null) }
    }

    fun setMessage(message: String?) {
        _state.update { it.copy(message = message) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun startPdfDownload(
        title: String,
        cacheKey: String,
        fetch: suspend () -> ByteArray,
    ) {
        pdfJob?.cancel()
        _state.update { it.copy(pdf = PdfDownloadUiState(title = title, loading = true), message = null) }
        pdfJob = viewModelScope.launch {
            try {
                val file = pdfCache.file(cacheKey, fetch)
                _state.update { current ->
                    current.copy(pdf = PdfDownloadUiState(title = title, file = file, loading = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val sessionExpired = ErrorMessages.isSessionExpired(e)
                if (sessionExpired) {
                    notifySessionExpired()
                }
                val message = if (sessionExpired) {
                    "Сессия истекла. Войдите снова."
                } else {
                    "Не удалось загрузить PDF. ${ErrorMessages.userMessage(e)}"
                }
                _state.update { current ->
                    current.copy(
                        pdf = PdfDownloadUiState(title = title, loading = false, error = message),
                    )
                }
            }
        }
    }

    private fun showPdfError(title: String, message: String) {
        pdfJob?.cancel()
        _state.update {
            it.copy(pdf = PdfDownloadUiState(title = title, loading = false, error = message))
        }
    }

    private fun handleError(error: Exception, onError: (String) -> Unit) {
        if (ErrorMessages.isSessionExpired(error)) {
            notifySessionExpired()
        } else {
            onError(ErrorMessages.userMessage(error))
        }
    }

    private fun notifySessionExpired() {
        if (!sessionExpiredNotified) {
            sessionExpiredNotified = true
            onSessionExpired()
        }
    }

    private companion object {
        const val HISTORY_WINDOW_MS = 366L * 86_400_000L
        const val DOCUMENTS_WINDOW_MS = 366L * 86_400_000L
    }
}
