package dev.debank.app.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.HomeAccountStyle
import dev.debank.app.data.HomeSectionId
import dev.debank.app.data.OperationView
import dev.debank.app.data.OperationsRepository
import dev.debank.app.data.QuickActionId
import dev.debank.app.data.SettingsSanitizer
import dev.debank.app.data.SettingsStore
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class HomeUiState(
    val accounts: List<AccountWithCards> = emptyList(),
    val recentOperations: List<OperationView> = emptyList(),
    val refreshing: Boolean = false,
    val error: String? = null,
    val lastUpdatedMs: Long? = null,
    val pendingAttempt: PaymentAttempt? = null,
    val initialLoading: Boolean = true,
    val homeSectionsOrder: List<HomeSectionId> = HomeSectionId.entries,
    val homeSectionsHidden: Set<HomeSectionId> = emptySet(),
    val quickActionsOrder: List<QuickActionId> = QuickActionId.entries,
    val quickActionsHidden: Set<QuickActionId> = emptySet(),
    val homeRecentLimit: Int = 3,
    val accountsHidden: Set<String> = emptySet(),
    val accountsCollapsed: Set<String> = emptySet(),
    val balancesHidden: Set<String> = emptySet(),
    val homeFocusAccountKey: String = AccountOrderKey.FOCUS_TOTAL,
    val homeAccountStyle: HomeAccountStyle = HomeAccountStyle.DETAILED,
    val showCardArt: Boolean = true,
    val showCardsOnHome: Boolean = true,
    val showOperationCategory: Boolean = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val accountsRepository: AccountsRepository,
    private val operationsRepository: OperationsRepository,
    private val onSessionExpired: () -> Unit,
    private val paymentJournal: PaymentJournal? = null,
    private val settingsStore: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var firstShowRequested = false
    private var sessionExpiredNotified = false
    private var refreshJob: Job? = null
    private var firstRefreshCompleted = false

    init {
        viewModelScope.launch {
            combine(
                settingsStore.preferences,
                accountsRepository.observeAccountsWithCards(),
            ) { prefs, accounts -> prefs to accounts }
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { (prefs, accounts) ->
                    val orderedAccounts = applyAccountOrder(accounts, prefs.accountOrder)
                    _state.update { current ->
                        current.copy(
                            accounts = orderedAccounts,
                            lastUpdatedMs = orderedAccounts.maxOfOrNull { item ->
                                item.account.updatedAt
                            },
                            homeSectionsOrder = prefs.homeSectionsOrder,
                            homeSectionsHidden = prefs.homeSectionsHidden,
                            quickActionsOrder = prefs.quickActionsOrder,
                            quickActionsHidden = prefs.quickActionsHidden,
                            homeRecentLimit = prefs.homeRecentLimit,
                            accountsHidden = prefs.accountsHidden,
                            accountsCollapsed = prefs.accountsCollapsed,
                            balancesHidden = prefs.balancesHidden,
                            homeFocusAccountKey = prefs.homeFocusAccountKey,
                            homeAccountStyle = prefs.homeAccountStyle,
                            showCardArt = prefs.showCardArt,
                            showCardsOnHome = prefs.showCardsOnHome,
                            showOperationCategory = prefs.showOperationCategory,
                            initialLoading = if (
                                orderedAccounts.isNotEmpty() || firstRefreshCompleted
                            ) {
                                false
                            } else {
                                current.initialLoading
                            },
                        )
                    }
                }
        }
        viewModelScope.launch {
            _state.map { it.homeRecentLimit }
                .distinctUntilChanged()
                .flatMapLatest { limit -> observeRecent(limit) }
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

    private fun observeRecent(limit: Int): Flow<List<OperationView>> {
        val startMs = System.currentTimeMillis() - RECENT_WINDOW_MS
        return operationsRepository.observeRecentOperations(startMs, limit)
            .catch { e ->
                if (e is CancellationException) throw e
            }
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

    /** Dismisses the inline error banner until the next refresh. */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /**
     * Collapses or expands an account card on Home. The account stays visible;
     * only its extra details/cards are hidden. Optimistically updates UI and
     * persists the opaque account key set.
     */
    fun toggleAccountCollapsed(key: String) {
        val sanitized = SettingsSanitizer.sanitizeAccountsCollapsed(listOf(key))
            .firstOrNull() ?: return
        val previous = _state.value.accountsCollapsed
        val next = if (sanitized in previous) {
            previous - sanitized
        } else {
            previous + sanitized
        }
        _state.update { it.copy(accountsCollapsed = next) }
        viewModelScope.launch {
            try {
                settingsStore.setAccountsCollapsed(next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(accountsCollapsed = previous) }
            }
        }
    }

    /**
     * Hides or reveals a single balance block on Home: the hero balance uses
     * [AccountOrderKey.FOCUS_TOTAL], account cards use opaque account keys.
     * The global `hide_balances` preference is not changed.
     */
    fun setBalanceHidden(key: String, hidden: Boolean) {
        val sanitized = SettingsSanitizer.sanitizeBalancesHidden(listOf(key))
            .firstOrNull() ?: return
        val previous = _state.value.balancesHidden
        val next = if (hidden) previous + sanitized else previous - sanitized
        if (previous == next) return
        _state.update { it.copy(balancesHidden = next) }
        viewModelScope.launch {
            try {
                settingsStore.setBalancesHidden(next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(balancesHidden = previous) }
            }
        }
    }

    /**
     * Selects the balance hero target: [AccountOrderKey.FOCUS_TOTAL] or an
     * opaque account key. Optimistically updates UI, then persists through the
     * sanitizing settings store.
     */
    fun setFocusAccount(key: String) {
        val sanitized = SettingsSanitizer.sanitizeHomeFocusAccountKey(key)
        val previous = _state.value.homeFocusAccountKey
        if (previous != sanitized) {
            _state.update { it.copy(homeFocusAccountKey = sanitized) }
        }
        viewModelScope.launch {
            try {
                settingsStore.setHomeFocusAccountKey(sanitized)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(homeFocusAccountKey = previous) }
            }
        }
    }

    private fun requestRefresh(force: Boolean) {
        if (refreshJob?.isActive == true) return
        _state.update { it.copy(refreshing = true, error = null) }
        refreshJob = viewModelScope.launch {
            try {
                var errorMessage: String? = null
                var sessionExpired = false

                try {
                    accountsRepository.refresh(force = force)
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
                        operationsRepository.refresh(force = force)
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
                firstRefreshCompleted = true
                _state.update { it.copy(refreshing = false, initialLoading = false) }
            }
        }
    }

    private companion object {
        const val RECENT_WINDOW_MS = 90L * 86_400_000L
    }
}
