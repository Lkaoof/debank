package dev.debank.app.feature.operations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.OperationView
import dev.debank.app.data.OperationsRepository
import dev.debank.app.data.SettingsStore
import dev.debank.app.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OperationsUiState(
    val periodDays: Int = 30,
    val query: String = "",
    val operations: List<OperationView> = emptyList(),
    val initialLoading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val selectedOperation: OperationView? = null,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class OperationsViewModel(
    private val repository: OperationsRepository,
    private val onSessionExpired: () -> Unit,
    private val settingsStore: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(OperationsUiState())
    val state: StateFlow<OperationsUiState> = _state.asStateFlow()

    private val periodDaysFlow = MutableStateFlow(DEFAULT_PERIOD_DAYS)
    private val queryFlow = MutableStateFlow("")

    private var firstShowRequested = false
    private var sessionExpiredNotified = false
    private var refreshJob: Job? = null
    private var userSelectedPeriod = false
    private var firstEmissionSeen = false
    private var firstRefreshCompleted = false

    init {
        viewModelScope.launch {
            val configuredDays = try {
                withContext(Dispatchers.IO) {
                    settingsStore.defaultPeriodDays.first()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val initialDays = configuredDays
                ?.takeIf { it in PERIOD_OPTIONS }
                ?: DEFAULT_PERIOD_DAYS
            if (!userSelectedPeriod) {
                periodDaysFlow.value = initialDays
                _state.update { it.copy(periodDays = initialDays) }
            }

            val debouncedQuery = queryFlow
                .debounce { query -> if (query.isBlank()) 0L else SEARCH_DEBOUNCE_MS }
                .distinctUntilChanged()
            combine(periodDaysFlow, debouncedQuery) { days, query -> days to query }
                .flatMapLatest { (days, query) ->
                    val startMs = System.currentTimeMillis() - days * DAY_MS
                    repository.observeOperations(startMs, query)
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { operations ->
                    firstEmissionSeen = true
                    _state.update {
                        it.copy(
                            operations = operations,
                            initialLoading = resolveInitialLoading(operations),
                        )
                    }
                }
        }
    }

    fun selectPeriod(days: Int) {
        if (days !in PERIOD_OPTIONS) return
        userSelectedPeriod = true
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
        requestRefresh(force = false)
    }

    /** Explicit user pull-to-refresh: bypasses the short freshness throttle. */
    fun refresh() {
        requestRefresh(force = true)
    }

    private fun requestRefresh(force: Boolean) {
        if (refreshJob?.isActive == true) return
        _state.update { it.copy(refreshing = true, error = null) }
        refreshJob = viewModelScope.launch {
            try {
                repository.refresh(force = force)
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
                firstRefreshCompleted = true
                _state.update {
                    it.copy(
                        initialLoading = if (firstEmissionSeen) {
                            resolveInitialLoading(it.operations)
                        } else {
                            it.initialLoading
                        },
                        refreshing = false,
                    )
                }
            }
        }
    }

    private fun resolveInitialLoading(operations: List<OperationView>): Boolean =
        !(firstEmissionSeen && (firstRefreshCompleted || operations.isNotEmpty()))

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
        private const val SEARCH_DEBOUNCE_MS = 250L
    }
}
