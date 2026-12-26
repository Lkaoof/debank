package dev.debank.app.feature.operations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.data.OperationView
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.LoadingPlaceholderList
import dev.debank.app.ui.components.MessageCard
import dev.debank.app.ui.theme.Dimens
import kotlin.math.abs

@Composable
fun OperationsScreen(
    viewModel: OperationsViewModel,
    onOpenReceipt: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshOnFirstShow()
    }
    val selected = state.selectedOperation
    BackHandler(enabled = selected != null || onBack != null) {
        if (selected != null) {
            viewModel.closeOperation()
        } else {
            onBack?.invoke()
        }
    }
    if (selected != null) {
        OperationDetailScreen(
            operation = selected,
            onBack = viewModel::closeOperation,
            onOpenReceipt = onOpenReceipt,
            modifier = modifier,
        )
    } else {
        OperationsList(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onSelectPeriod = viewModel::selectPeriod,
            onRefresh = viewModel::refresh,
            onClearError = viewModel::clearError,
            onOpenOperation = viewModel::openOperation,
            onBack = onBack,
            modifier = modifier,
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun OperationsList(
    state: OperationsUiState,
    onQueryChange: (String) -> Unit,
    onSelectPeriod: (Int) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onOpenOperation: (OperationView) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val error = state.error
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            DebankTopBar(
                title = stringResource(R.string.ops_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            if (error != null && state.operations.isNotEmpty()) {
                ErrorBanner(
                    message = error,
                    onRetry = onRefresh,
                    onDismiss = onClearError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceSm),
                )
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceSm),
                placeholder = { Text(stringResource(R.string.ops_search_placeholder)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(Dimens.iconSize),
                    )
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.size(Dimens.touchTarget),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_clear),
                                contentDescription = stringResource(R.string.cd_clear_search),
                                modifier = Modifier.size(Dimens.iconSizeSmall),
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { focusManager.clearFocus() },
                ),
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.spaceLg),
                horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceXs),
            ) {
                for (days in OperationsViewModel.PERIOD_OPTIONS) {
                    FilterChip(
                        selected = state.periodDays == days,
                        onClick = { onSelectPeriod(days) },
                        label = { Text(periodOptionLabel(days)) },
                    )
                }
            }
            PullToRefreshBox(
                isRefreshing = state.refreshing && !state.initialLoading,
                onRefresh = onRefresh,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    state.initialLoading -> {
                        LoadingPlaceholderList(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceMd),
                            count = 5,
                            itemHeight = Dimens.skeletonHeight,
                        )
                    }

                    error != null && state.operations.isEmpty() -> {
                        CenteredScrollable {
                            MessageCard(
                                title = stringResource(R.string.ops_error_title),
                                body = error,
                                isError = true,
                                actionLabel = stringResource(R.string.retry),
                                onAction = onRefresh,
                            )
                        }
                    }

                    state.operations.isEmpty() -> {
                        CenteredScrollable {
                            if (state.query.isNotBlank()) {
                                EmptyState(
                                    title = stringResource(R.string.ops_empty_search_title),
                                    icon = painterResource(R.drawable.ic_search),
                                    actionLabel = stringResource(R.string.ops_empty_search_action),
                                    onAction = { onQueryChange("") },
                                )
                            } else {
                                EmptyState(
                                    title = stringResource(R.string.ops_empty_period_title),
                                    icon = painterResource(R.drawable.ic_history),
                                    actionLabel = stringResource(R.string.ops_empty_period_action),
                                    onAction = onRefresh,
                                )
                            }
                        }
                    }

                    else -> {
                        val groups = remember(state.operations) {
                            groupOperationsByDayMoscow(state.operations)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = Dimens.spaceLg),
                        ) {
                            groups.forEach { group ->
                                stickyHeader(
                                    key = "header-${group.dayEpoch ?: "none"}",
                                    contentType = "header",
                                ) {
                                    DayHeader(text = group.header)
                                }
                                items(
                                    items = group.operations,
                                    key = { operation -> "op-${operation.id}" },
                                    contentType = { "operation" },
                                ) { operation ->
                                    OperationRow(
                                        operation = operation,
                                        onClick = { onOpenOperation(operation) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredScrollable(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spaceLg, vertical = Dimens.space2xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
private fun periodOptionLabel(days: Int): String = when (days) {
    7 -> stringResource(R.string.ops_period_7)
    30 -> stringResource(R.string.ops_period_30)
    90 -> stringResource(R.string.ops_period_90)
    else -> stringResource(R.string.ops_period_days, days)
}

@Composable
private fun DayHeader(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .semantics { heading() }
            .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceSm),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun OperationRow(
    operation: OperationView,
    onClick: () -> Unit,
) {
    val timeText = remember(operation.timeMs) {
        operationTimeOnlyMoscow(operation.timeMs)
    }
    val category = operation.categoryName.trim()
    val meta = if (category.isNotEmpty()) "$category · $timeText" else timeText
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = operation.description.ifBlank {
                    stringResource(R.string.ops_no_description)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Dimens.space2xs))
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Dimens.spaceMd))
        AmountText(
            amountMinor = abs(operation.amountMinor),
            currency = operation.currency,
            income = !operation.isDebit,
            maskable = true,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
        )
    }
}
