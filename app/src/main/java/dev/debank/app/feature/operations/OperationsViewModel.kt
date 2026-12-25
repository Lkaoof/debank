package dev.debank.app.feature.operations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.OperationView
import dev.debank.app.data.OperationsRepository
import dev.debank.app.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OperationsUiState(
    val periodDays: Int = 30,
    val query: String = "",
    val operations: List<OperationView> = emptyList(),
    val refreshing: Boolean = false,
    val error: String? = null,
    val selectedOperation: OperationView? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class OperationsViewModel(
    private val repository: OperationsRepository,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(OperationsUiState())
    val state: StateFlow<OperationsUiState> = _state.asStateFlow()

    private val periodDaysFlow = MutableStateFlow(DEFAULT_PERIOD_DAYS)
    private val queryFlow = MutableStateFlow("")

    private var firstShowRequested = false
    private var sessionExpiredNotified = false
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            combine(periodDaysFlow, queryFlow) { days, query -> days to query }
                .flatMapLatest { (days, query) ->
                    val startMs = System.currentTimeMillis() - days * DAY_MS
                    repository.observeOperations(startMs, query)
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { operations ->
                    _state.update { it.copy(operations = operations) }
                }
        }
    }

    fun selectPeriod(days: Int) {
        if (days !in PERIOD_OPTIONS) return
        periodDaysFlow.value = days
        _state.update { it.copy(periodDays = days) }
    }

    fun onQueryChange(value: String) {
        queryFlow.value = value
        _state.update { it.copy(query = value) }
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
                repository.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ErrorMessages.isSessionExpired(e)) {
                    if (!sessionExpiredNotified) {
                        sessionExpiredNotified = true
                        onSessionExpired()
                    }
                } else {
                    _state.update { it.copy(error = ErrorMessages.userMessage(e)) }
                }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun openOperation(operation: OperationView) {
        _state.update { it.copy(selectedOperation = operation) }
    }

    fun closeOperation() {
        _state.update { it.copy(selectedOperation = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    companion object {
        val PERIOD_OPTIONS: List<Int> = listOf(7, 30, 90)
        private const val DEFAULT_PERIOD_DAYS = 30
        private const val DAY_MS = 86_400_000L
    }
}
