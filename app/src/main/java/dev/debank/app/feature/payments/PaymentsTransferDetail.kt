package dev.debank.app.feature.payments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.R
import dev.debank.app.data.OperationView
import dev.debank.app.feature.operations.operationStatusLabel
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.DebankScreenFrame
import dev.debank.app.ui.components.DetailRow
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.formatOperationTime

/**
 * Pushed transfer detail rendered inside the Payments tab (shared top bar/back
 * owned by [PaymentsScreen]). Shows the operation facts and the receipt action
 * when the operation carries a payment id; otherwise an explicit unavailable note.
 */
@Composable
internal fun TransferDetailContent(
    operation: OperationView,
    onOpenReceipt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fallback = stringResource(R.string.pay_transfer_fallback)
    val description = operation.description.trim().ifBlank { fallback }
    val paymentId = remember(operation.rawJson) { operationPaymentId(operation) }
    val timeText = remember(operation.operationTimeMs, operation.debitingTimeMs) {
        formatOperationTime(operation.operationTimeMs ?: operation.debitingTimeMs)
    }
    val statusText = remember(operation.status) { operationStatusLabel(operation.status) }
    val category = remember(operation.categoryName) { operation.categoryName.trim() }
    val recipient = remember(operation.merchant, operation.description) {
        operation.merchant.trim().ifBlank { operation.description.trim() }
    }
    val card = remember(operation.cardMasked) { operation.cardMasked.trim() }
    val currency = remember(operation.currency) {
        operation.currency.trim().ifBlank { "RUB" }
    }

    DebankScreenFrame(
        modifier = modifier,
        maxContentWidth = Dimens.contentMaxWidthForm,
        scrollable = true,
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        Text(
            text = description,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        AmountText(
            amountMinor = operation.amountMinor,
            currency = currency,
            income = !operation.isDebit,
            maskable = true,
            emphasized = true,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Start,
        )
        DebankCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd)) {
                DetailRow(
                    label = stringResource(R.string.pay_detail_status),
                    value = statusText,
                )
                DetailRow(
                    label = stringResource(R.string.pay_detail_time),
                    value = timeText,
                )
                if (category.isNotEmpty()) {
                    DetailRow(
                        label = stringResource(R.string.pay_detail_category),
                        value = category,
                    )
                }
                if (recipient.isNotEmpty()) {
                    DetailRow(
                        label = stringResource(R.string.pay_detail_recipient),
                        value = recipient,
                    )
                }
                if (card.isNotEmpty()) {
                    DetailRow(
                        label = stringResource(R.string.pay_detail_card),
                        value = card,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.pay_detail_receipt_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (paymentId.isNotBlank()) {
            PrimaryButton(
                text = stringResource(R.string.pay_open_receipt),
                onClick = { onOpenReceipt(paymentId) },
            )
        } else {
            Text(
                text = stringResource(R.string.pay_detail_receipt_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
