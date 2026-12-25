package dev.debank.app.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.CardView
import dev.debank.app.data.OperationView
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.feature.operations.signedOperationAmount
import dev.debank.app.util.MoneyFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenHistory: () -> Unit = {},
    onTransfer: () -> Unit = {},
    onQrPay: () -> Unit = {},
    onResumePending: (PaymentAttempt) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshOnFirstShow()
    }
    HomeContent(
        state = state,
        onRefresh = viewModel::refresh,
        onOpenHistory = onOpenHistory,
        onTransfer = onTransfer,
        onQrPay = onQrPay,
        onResumePending = onResumePending,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    state: HomeUiState,
    onRefresh: () -> Unit,
    onOpenHistory: () -> Unit,
    onTransfer: () -> Unit,
    onQrPay: () -> Unit,
    onResumePending: (PaymentAttempt) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totals = totalByCurrency(state.accounts)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "debank",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.error?.let { error ->
                    item(key = "error") {
                        ErrorBanner(
                            message = error,
                            hasCachedData = state.accounts.isNotEmpty() ||
                                state.recentOperations.isNotEmpty(),
                        )
                    }
                }

                state.pendingAttempt?.let { attempt ->
                    item(key = "pending-payment") {
                        PendingPaymentBanner(
                            attempt = attempt,
                            onResume = { onResumePending(attempt) },
                        )
                    }
                }

                if (state.accounts.isEmpty()) {
                    item(key = "empty-accounts") {
                        EmptyAccounts(refreshing = state.refreshing)
                    }
                } else {
                    item(key = "total-balance") {
                        TotalBalance(totals = totals)
                    }
                    item(key = "actions") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                onClick = onTransfer,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Перевести")
                            }
                            OutlinedButton(
                                onClick = onQrPay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Оплатить по QR")
                            }
                        }
                    }
                    item(key = "accounts-header") {
                        SectionTitle("Счета")
                    }
                    items(
                        items = state.accounts,
                        key = { item -> item.account.id },
                    ) { item ->
                        AccountCard(item = item)
                    }
                    item(key = "recent-header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Последние операции",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenHistory) {
                                Text("Все операции")
                            }
                        }
                    }
                    if (state.recentOperations.isEmpty()) {
                        item(key = "recent-empty") {
                            Text(
                                text = "Операций пока нет.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(
                            items = state.recentOperations,
                            key = { operation -> "recent-${operation.id}" },
                        ) { operation ->
                            RecentOperationRow(operation = operation)
                        }
                    }
                }

                state.lastUpdatedMs?.let { updatedAt ->
                    item(key = "last-updated") {
                        Text(
                            text = "Обновлено: ${MoneyFormat.formatOperationTime(updatedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingPaymentBanner(
    attempt: PaymentAttempt,
    onResume: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Есть незавершённый перевод",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${attempt.recipientLabel.ifBlank { "Получатель" }} · " +
                    MoneyFormat.formatMinor(attempt.totalMinor, attempt.currency.ifBlank { "RUB" }),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = when (attempt.status) {
                    PaymentAttemptStatus.AWAITING_CONFIRMATION ->
                        "Ожидает ввода кода подтверждения."
                    PaymentAttemptStatus.UNKNOWN, PaymentAttemptStatus.EXECUTING ->
                        "Статус неизвестен — проверьте перед новым переводом."
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onResume,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION) {
                        "Продолжить подтверждение"
                    } else {
                        "Проверить статус"
                    },
                )
            }
        }
    }
}

@Composable
private fun ErrorBanner(message: String, hasCachedData: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
            if (hasCachedData) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Нет связи — показаны сохранённые данные.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun EmptyAccounts(refreshing: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (refreshing) {
            CircularProgressIndicator(modifier = Modifier.size(32.dp))
        }
        Text(
            text = "Нет счетов. Потяните вниз, чтобы обновить.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun TotalBalance(totals: List<CurrencyTotal>) {
    if (totals.isEmpty()) return
    val primary = totals.firstOrNull { it.currency == "RUB" || it.currency == "RUR" }
        ?: totals.first()
    val primaryCurrency = if (primary.currency == "RUB" || primary.currency == "RUR") {
        "RUB"
    } else {
        primary.currency
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Общий баланс",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = MoneyFormat.formatMinor(primary.totalMinor, primaryCurrency),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        for (total in totals) {
            if (total == primary) continue
            Spacer(Modifier.height(4.dp))
            Text(
                text = MoneyFormat.formatMinor(total.totalMinor, total.currency),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountCard(item: AccountWithCards) {
    val account = item.account
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.name.ifBlank { "Счёт" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = accountTypeLabel(account.accountType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = account.balanceMinor
                        ?.let { MoneyFormat.formatMinor(it, account.currency) }
                        ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if ((account.balanceMinor ?: 0L) < 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            val status = accountStatusLabel(account.status)
            if (status != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Статус: $status",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isCreditAccount(account.accountType)) {
                account.creditLimitMinor?.let { limit ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Кредитный лимит: ${MoneyFormat.formatMinor(limit, account.currency)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                account.debtMinor?.let { debt ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Задолженность: ${MoneyFormat.formatMinor(debt, account.currency)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (item.cards.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (card in item.cards) {
                        CardRow(card = card)
                    }
                }
            }
        }
    }
}

@Composable
private fun CardRow(card: CardView) {
    val masked = card.maskedNumber.ifBlank { MoneyFormat.maskCardNumber(card.id) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = masked,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = card.name.ifBlank { "Карта" },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = buildList {
                if (card.paymentSystem.isNotBlank()) add(card.paymentSystem.uppercase(Locale.ROOT))
                if (card.isVirtual) add("виртуальная")
                if (card.status.isNotBlank()) add(card.status)
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RecentOperationRow(operation: OperationView) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = operation.description.ifBlank { "Без описания" },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (operation.categoryName.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = operation.categoryName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = MoneyFormat.formatOperationTime(operation.timeMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = signedOperationAmount(operation),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (operation.isDebit) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                textAlign = TextAlign.End,
            )
        }
    }
}
