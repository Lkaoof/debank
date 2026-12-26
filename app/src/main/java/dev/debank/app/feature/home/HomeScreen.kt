package dev.debank.app.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.HomeSectionId
import dev.debank.app.data.OperationView
import dev.debank.app.data.QuickActionId
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.LoadingPlaceholder
import dev.debank.app.ui.components.OfflineBanner
import dev.debank.app.ui.components.SectionHeader
import dev.debank.app.ui.theme.Dimens

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenHistory: () -> Unit = {},
    onOpenPayments: () -> Unit = {},
    onTransfer: () -> Unit = {},
    onQrPay: () -> Unit = {},
    onResumePending: (PaymentAttempt) -> Unit = {},
    onOpenOperation: (OperationView) -> Unit = {},
    onOpenSettingsInterface: () -> Unit = {},
    showPaymentsEntry: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        // Let cached Home draw its first frame before starting network refresh work.
        withFrameNanos { }
        viewModel.refreshOnFirstShow()
    }
    HomeContent(
        state = state,
        onRefresh = viewModel::refresh,
        onClearError = viewModel::clearError,
        onOpenHistory = onOpenHistory,
        onOpenPayments = onOpenPayments,
        onTransfer = onTransfer,
        onQrPay = onQrPay,
        onResumePending = onResumePending,
        onOpenOperation = onOpenOperation,
        onOpenSettingsInterface = onOpenSettingsInterface,
        onSelectFocus = viewModel::setFocusAccount,
        onToggleAccountCollapsed = viewModel::toggleAccountCollapsed,
        onSetBalanceHidden = viewModel::setBalanceHidden,
        showPaymentsEntry = showPaymentsEntry,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    state: HomeUiState,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPayments: () -> Unit,
    onTransfer: () -> Unit,
    onQrPay: () -> Unit,
    onResumePending: (PaymentAttempt) -> Unit,
    onOpenOperation: (OperationView) -> Unit,
    onOpenSettingsInterface: () -> Unit,
    onSelectFocus: (String) -> Unit,
    onToggleAccountCollapsed: (String) -> Unit,
    onSetBalanceHidden: (String, Boolean) -> Unit,
    showPaymentsEntry: Boolean,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            DebankTopBar(title = stringResource(R.string.app_name))
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val horizontalPadding = if (maxWidth >= Dimens.wideBreakpoint) {
                    Dimens.screenPaddingWide
                } else {
                    Dimens.screenPaddingCompact
                }
                val visibleSections = remember(
                    state.homeSectionsOrder,
                    state.homeSectionsHidden,
                ) {
                    state.homeSectionsOrder.filterNot { it in state.homeSectionsHidden }
                }
                val visibleQuickActions = remember(
                    state.quickActionsOrder,
                    state.quickActionsHidden,
                ) {
                    val ordered = LinkedHashSet<QuickActionId>()
                    for (action in state.quickActionsOrder) {
                        if (action !in state.quickActionsHidden) ordered.add(action)
                    }
                    for (action in QuickActionId.entries) {
                        if (action !in state.quickActionsHidden) ordered.add(action)
                    }
                    ordered.take(2).toList()
                }
                val recentOperations = remember(
                    state.recentOperations,
                    state.homeRecentLimit,
                ) {
                    state.recentOperations.take(state.homeRecentLimit)
                }
                val visibleAccounts = remember(
                    state.accounts,
                    state.accountsHidden,
                ) {
                    filterHiddenAccounts(state.accounts, state.accountsHidden)
                }
                val showQuickActions = HomeSectionId.ACTIONS in visibleSections &&
                    visibleQuickActions.isNotEmpty()
                val paymentsEntryNearTop = showPaymentsEntry &&
                    (state.initialLoading || !showQuickActions)
                val errorMessage = state.error
                val pendingAttempt = state.pendingAttempt
                val hasCachedData = state.accounts.isNotEmpty() ||
                    state.recentOperations.isNotEmpty()

                LazyColumn(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxHeight()
                        .widthIn(max = Dimens.maxContentWidth)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        horizontal = horizontalPadding,
                        vertical = Dimens.spaceMd,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Dimens.listItemSpacing),
                ) {
                    if (errorMessage != null) {
                        item(key = "pinned-error") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                            ) {
                                ErrorBanner(
                                    message = errorMessage,
                                    onRetry = onRefresh,
                                    onDismiss = onClearError,
                                )
                                if (hasCachedData) {
                                    OfflineBanner()
                                }
                            }
                        }
                    }
                    if (pendingAttempt != null) {
                        item(key = "pinned-pending") {
                            PendingPaymentCard(
                                attempt = pendingAttempt,
                                onResume = { onResumePending(pendingAttempt) },
                            )
                        }
                    }
                    if (paymentsEntryNearTop) {
                        item(key = "pinned-payments-entry") {
                            PaymentsEntryCard(onClick = onOpenPayments)
                        }
                    }

                    if (visibleSections.isEmpty()) {
                        item(key = "section-all-hidden") {
                            EmptyState(
                                title = stringResource(R.string.home_all_hidden_title),
                                actionLabel = stringResource(R.string.home_all_hidden_action),
                                onAction = onOpenSettingsInterface,
                            )
                        }
                    } else if (state.initialLoading) {
                        item(key = "home-loading") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(Dimens.listItemSpacing),
                            ) {
                                LoadingPlaceholder()
                                LoadingPlaceholder()
                                LoadingPlaceholder()
                            }
                        }
                    } else {
                        visibleSections.forEach { section ->
                            when (section) {
                                HomeSectionId.BALANCE -> {
                                    item(key = "section-balance") {
                                        BalanceHeroCard(
                                            accounts = visibleAccounts,
                                            hiddenKeys = state.accountsHidden,
                                            focusKey = state.homeFocusAccountKey,
                                            onSelectFocus = onSelectFocus,
                                            balanceHidden = AccountOrderKey.FOCUS_TOTAL in
                                                state.balancesHidden,
                                            onBalanceHiddenChange = { hidden ->
                                                onSetBalanceHidden(
                                                    AccountOrderKey.FOCUS_TOTAL,
                                                    hidden,
                                                )
                                            },
                                        )
                                    }
                                }

                                HomeSectionId.ACTIONS -> {
                                    if (showQuickActions) {
                                        item(key = "section-actions") {
                                            QuickActionsRow(
                                                actions = visibleQuickActions,
                                                onTransfer = onTransfer,
                                                onQrPay = onQrPay,
                                            )
                                        }
                                        if (showPaymentsEntry) {
                                            item(key = "section-payments-entry") {
                                                PaymentsEntryCard(onClick = onOpenPayments)
                                            }
                                        }
                                    }
                                }

                                HomeSectionId.ACCOUNTS -> {
                                    item(key = "section-accounts-header") {
                                        SectionHeader(
                                            title = stringResource(R.string.home_accounts_title),
                                        )
                                    }
                                    if (state.accounts.isEmpty()) {
                                        item(key = "section-accounts-empty") {
                                            EmptyState(
                                                title = stringResource(
                                                    R.string.home_accounts_empty_title,
                                                ),
                                                actionLabel = stringResource(
                                                    R.string.home_accounts_empty_action,
                                                ),
                                                onAction = onRefresh,
                                            )
                                        }
                                    } else if (visibleAccounts.isEmpty()) {
                                        item(key = "section-accounts-all-hidden") {
                                            EmptyState(
                                                title = stringResource(
                                                    R.string.home_accounts_all_hidden_title,
                                                ),
                                                text = stringResource(
                                                    R.string.home_accounts_all_hidden_text,
                                                ),
                                                actionLabel = stringResource(
                                                    R.string.home_accounts_all_hidden_action,
                                                ),
                                                onAction = onOpenSettingsInterface,
                                            )
                                        }
                                    } else {
                                        items(
                                            items = visibleAccounts,
                                            key = { item -> "account-${item.account.id}" },
                                        ) { item ->
                                            val accountKey = remember(item.account.id) {
                                                AccountOrderKey.of(item.account.id)
                                            }
                                            val expanded = accountKey !in state.accountsCollapsed
                                            AccountCard(
                                                item = item,
                                                style = state.homeAccountStyle,
                                                showCardArt = state.showCardArt,
                                                showCardsOnHome = state.showCardsOnHome,
                                                balanceHidden = accountKey in
                                                    state.balancesHidden,
                                                onBalanceHiddenChange = { hidden ->
                                                    onSetBalanceHidden(accountKey, hidden)
                                                },
                                                expanded = expanded,
                                                onToggleExpanded = {
                                                    onToggleAccountCollapsed(accountKey)
                                                },
                                            )
                                        }
                                    }
                                }

                                HomeSectionId.RECENT -> {
                                    item(key = "section-recent-header") {
                                        SectionHeader(
                                            title = stringResource(R.string.home_recent_title),
                                            actionLabel = stringResource(
                                                R.string.home_recent_action_all,
                                            ),
                                            onAction = onOpenHistory,
                                        )
                                    }
                                    if (recentOperations.isEmpty()) {
                                        item(key = "section-recent-empty") {
                                            Text(
                                                text = stringResource(R.string.home_recent_empty),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        item(key = "section-recent-card") {
                                            RecentOperationsCard(
                                                operations = recentOperations,
                                                onOpenOperation = onOpenOperation,
                                                showCategory = state.showOperationCategory,
                                            )
                                        }
                                    }
                                }

                                HomeSectionId.UPDATED -> {
                                    item(key = "section-updated") {
                                        UpdatedCaption(lastUpdatedMs = state.lastUpdatedMs)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
