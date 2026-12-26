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
    val transfersInitialLoading: Boolean = true,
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
    val downloadingKey: String? = null,
    val message: String? = null,
)

data class PdfDownloadUiState(
    val title: String,
    val fileName: String = "",
    val file: File? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val canRetry: Boolean = false,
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
    private var detailJob: Job? = null
    private var lastPdfRetry: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            try {
                val startMs = System.currentTimeMillis() - HISTORY_WINDOW_MS
                operationsRepository.observeTransferOperations(startMs)
                    .catch { error ->
                        if (error is CancellationException) throw error
                        _state.update { it.copy(transfersInitialLoading = false) }
                    }
                    .collect { operations ->
                        _state.update { current ->
                            val selected = current.selectedTransfer?.let { selected ->
                                operations.firstOrNull { op -> op.id == selected.id }
                                    ?.let { fresh ->
                                        if (selected.rawJson.isNotEmpty()) {
                                            fresh.copy(rawJson = selected.rawJson)
                                        } else {
                                            fresh
                                        }
                                    }
                                    ?: selected
                            }
                            current.copy(
                                transfers = operations,
                                transfersInitialLoading = false,
                                selectedTransfer = selected,
                            )
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(transfersInitialLoading = false) }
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
        _state.update {
            it.copy(
                transfersRefreshing = true,
                transfersError = null,
            )
        }
        transfersJob = viewModelScope.launch {
            try {
                operationsRepository.refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e) { message ->
                    _state.update { it.copy(transfersError = message) }
                }
            } finally {
                _state.update {
                    it.copy(
                        transfersRefreshing = false,
                        transfersInitialLoading = false,
                    )
                }
            }
        }
    }

    fun clearTransfersError() {
        _state.update { it.copy(transfersError = null) }
    }

    fun clearDocsError() {
        _state.update { it.copy(docsError = null) }
    }

    fun clearStatementsError() {
        _state.update { it.copy(statementsError = null) }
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
        detailJob?.cancel()
        _state.update { it.copy(selectedTransfer = operation) }
        if (operation.rawJson.isNotEmpty()) return
        detailJob = viewModelScope.launch {
            val full = try {
                operationsRepository.getOperation(operation.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            _state.update { current ->
                if (current.selectedTransfer?.id == full.id) {
                    current.copy(selectedTransfer = full)
                } else {
                    current
                }
            }
        }
    }

    fun closeTransfer() {
        detailJob?.cancel()
        _state.update { it.copy(selectedTransfer = null) }
    }

    fun downloadOperationReceipt(operation: OperationView) {
        val paymentId = operationPaymentId(operation)
        if (paymentId.isEmpty()) {
            showPdfError(
                title = "Чек",
                fileName = "",
                message = "В операции нет идентификатора платежа для запроса чека.",
            )
            return
        }
        val title = "Чек"
        val cacheKey = pdfCacheKey("receipt", paymentId)
        val fileName = friendlyPdfName(
            title = title,
            dateMs = operation.operationTimeMs ?: operation.debitingTimeMs,
            shortKey = shortPdfKey(cacheKey),
        )
        lastPdfRetry = { downloadOperationReceipt(operation) }
        startPdfDownload(
            title = title,
            fileName = fileName,
            cacheKey = cacheKey,
            itemKey = cacheKey,
        ) {
            documentsRepository.receiptPdf(paymentId)
        }
    }

    fun downloadBankDocument(document: BankDocument) {
        val cacheKey = bankDocumentCacheKey(document)
        val title = document.title.ifBlank { "Документ" }
        if (cacheKey.isEmpty()) {
            showPdfError(
                title = title,
                fileName = "",
                message = "У документа нет идентификатора для загрузки.",
            )
            return
        }
        val fileName = friendlyPdfName(
            title = title,
            dateMs = document.creationDateMs,
            shortKey = shortPdfKey(cacheKey),
        )
        val documentId = document.id.trim()
        lastPdfRetry = { downloadBankDocument(document) }
        startPdfDownload(
            title = title,
            fileName = fileName,
            cacheKey = cacheKey,
            itemKey = cacheKey,
        ) {
            documentsRepository.bankDocumentPdf(documentId)
        }
    }

    fun downloadStatement(statement: AccountStatement) {
        val cacheKey = statementCacheKey(statement)
        val title = statement.title.ifBlank { "Выписка по счёту" }
        if (cacheKey.isEmpty()) {
            showPdfError(
                title = title,
                fileName = "",
                message = "Недостаточно данных для загрузки выписки.",
            )
            return
        }
        val fileName = friendlyPdfName(
            title = title,
            dateMs = statement.periodEndMs ?: statement.periodStartMs ?: statement.createdAtMs,
            shortKey = shortPdfKey(cacheKey),
        )
        val accountId = statement.accountId.trim()
        val statementId = statement.id.trim()
        lastPdfRetry = { downloadStatement(statement) }
        startPdfDownload(
            title = title,
            fileName = fileName,
            cacheKey = cacheKey,
            itemKey = cacheKey,
        ) {
            documentsRepository.statementPdf(accountId, statementId)
        }
    }

    fun retryPdf() {
        lastPdfRetry?.invoke()
    }

    fun dismissPdf() {
        pdfJob?.cancel()
        pdfJob = null
        lastPdfRetry = null
        _state.update { it.copy(pdf = null, downloadingKey = null) }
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

    private fun startPdfDownload(
        title: String,
        fileName: String,
        cacheKey: String,
        itemKey: String,
        fetch: suspend () -> ByteArray,
    ) {
        pdfJob?.cancel()
        _state.update {
            it.copy(
                pdf = PdfDownloadUiState(
                    title = title,
                    fileName = fileName,
                    loading = true,
                    canRetry = true,
                ),
                downloadingKey = itemKey,
                message = null,
            )
        }
        pdfJob = viewModelScope.launch {
            try {
                val file = pdfCache.file(cacheKey, fetch)
                _state.update { current ->
                    if (current.downloadingKey != itemKey) {
                        current
                    } else {
                        current.copy(
                            pdf = PdfDownloadUiState(
                                title = title,
                                fileName = fileName,
                                file = file,
                                loading = false,
                            ),
                            downloadingKey = null,
                        )
                    }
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
                    if (current.downloadingKey != itemKey) {
                        current
                    } else {
                        current.copy(
                            pdf = PdfDownloadUiState(
                                title = title,
                                fileName = fileName,
                                loading = false,
                                error = message,
                                canRetry = true,
                            ),
                            downloadingKey = null,
                        )
                    }
                }
            }
        }
    }

    private fun showPdfError(title: String, fileName: String, message: String) {
        pdfJob?.cancel()
        pdfJob = null
        lastPdfRetry = null
        _state.update {
            it.copy(
                pdf = PdfDownloadUiState(
                    title = title,
                    fileName = fileName,
                    loading = false,
                    error = message,
                ),
                downloadingKey = null,
            )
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
