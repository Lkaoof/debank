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
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.LoadingPlaceholderList
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.formatOperationTime

/**
 * Completed attempts with receipts: header and compact clickable rows. Receipt
 * loading/actions happen in the root-level sheet via [onOpenReceipt].
 */
internal fun LazyListScope.receiptsSection(
    completed: List<PaymentAttempt>,
    loaded: Boolean,
    onOpenReceipt: (String) -> Unit,
) {
    item(key = "payments-receipts-header", contentType = "section-header") {
        PaymentsSectionHeader(title = stringResource(R.string.pay_receipts_title))
    }
    when {
        !loaded -> {
            item(key = "payments-receipts-loading", contentType = "skeleton") {
                LoadingPlaceholderList(count = 1)
            }
        }

        completed.isEmpty() -> {
            item(key = "payments-receipts-empty", contentType = "empty") {
                EmptyState(
                    title = stringResource(R.string.pay_receipts_empty_title),
                    text = stringResource(R.string.pay_receipts_empty_text),
                    icon = painterResource(R.drawable.ic_history),
                )
            }
        }

        else -> {
            items(
                items = completed,
                key = { attempt -> "payments-receipt-${attempt.key}" },
                contentType = { "receipt-row" },
            ) { attempt ->
                ReceiptAttemptRow(
                    attempt = attempt,
                    onOpenReceipt = onOpenReceipt,
                )
            }
        }
    }
}

@Composable
private fun ReceiptAttemptRow(
    attempt: PaymentAttempt,
    onOpenReceipt: (String) -> Unit,
) {
    val title = stringResource(R.string.pay_receipt_row_title)
    val recipientFallback = stringResource(R.string.pay_recipient_fallback)
    val recipient = attempt.recipientLabel.trim().ifBlank { recipientFallback }
    val timeText = remember(attempt.updatedAtMs) {
        formatOperationTime(attempt.updatedAtMs)
    }
    val paymentId = remember(attempt.paymentId) { attempt.paymentId.trim() }
    val available = paymentId.isNotEmpty()
    val unavailableText = stringResource(R.string.pay_receipt_unavailable)
    val currency = remember(attempt.currency) {
        attempt.currency.trim().ifBlank { "RUB" }
    }
    val onClick: (() -> Unit)? = if (available) {
        { onOpenReceipt(paymentId) }
    } else {
        null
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
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Dimens.space2xs))
                Text(
                    text = recipient,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimens.space2xs))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!available) {
                    Spacer(Modifier.height(Dimens.space2xs))
                    Text(
                        text = unavailableText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(Dimens.spaceMd))
            AmountText(
                amountMinor = attempt.totalMinor,
                currency = currency,
                signed = false,
                maskable = true,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
            )
        }
    }
}
