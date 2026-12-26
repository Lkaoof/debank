package dev.debank.app.feature.payments

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.R
import dev.debank.app.data.OperationView
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.LoadingPlaceholderList
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.formatOperationTime

/** Transfers history section: refresh header, honest loading/error/empty states, compact rows. */
internal fun LazyListScope.transfersSection(
    state: PaymentsExtrasUiState,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onSelectTransfer: (OperationView) -> Unit,
) {
    item(key = "payments-transfers-header", contentType = "section-header") {
        PaymentsSectionHeader(
            title = stringResource(R.string.pay_transfers_title),
            actionLabel = if (state.transfersRefreshing) {
                stringResource(R.string.pay_refreshing)
            } else {
                stringResource(R.string.pay_refresh)
            },
            onAction = onRefresh,
            actionEnabled = !state.transfersRefreshing && !state.transfersInitialLoading,
            loading = state.transfersRefreshing,
        )
    }
    state.transfersError?.let { error ->
        item(key = "payments-transfers-error", contentType = "banner") {
            ErrorBanner(
                message = error,
                onRetry = onRefresh,
                onDismiss = onDismissError,
            )
        }
    }
    when {
        state.transfersInitialLoading && state.transfers.isEmpty() -> {
            item(key = "payments-transfers-loading", contentType = "skeleton") {
                LoadingPlaceholderList(count = 2)
            }
        }

        state.transfers.isEmpty() && state.transfersError == null -> {
            item(key = "payments-transfers-empty", contentType = "empty") {
                EmptyState(
                    title = stringResource(R.string.pay_transfers_empty_title),
                    text = stringResource(R.string.pay_transfers_empty_text),
                    icon = painterResource(R.drawable.ic_transfer),
                    actionLabel = stringResource(R.string.pay_refresh),
                    onAction = onRefresh,
                )
            }
        }

        else -> {
            items(
                items = state.transfers,
                key = { operation -> "payments-transfer-${operation.id}" },
                contentType = { "transfer-row" },
            ) { operation ->
                TransferOperationRow(
                    operation = operation,
                    onClick = { onSelectTransfer(operation) },
                )
            }
        }
    }
}

@Composable
private fun TransferOperationRow(
    operation: OperationView,
    onClick: () -> Unit,
) {
    val fallback = stringResource(R.string.pay_transfer_fallback)
    val description = operation.description.trim().ifBlank { fallback }
    val timeText = remember(operation.operationTimeMs, operation.debitingTimeMs) {
        formatOperationTime(operation.operationTimeMs ?: operation.debitingTimeMs)
    }
    val currency = remember(operation.currency) {
        operation.currency.trim().ifBlank { "RUB" }
    }

    DebankCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = Dimens.nestedRowPadding,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Dimens.space2xs))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(Dimens.spaceMd))
            AmountText(
                amountMinor = operation.amountMinor,
                currency = currency,
                income = !operation.isDebit,
                maskable = true,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
            )
        }
    }
}
