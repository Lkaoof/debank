package dev.debank.app.feature.operations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.R
import dev.debank.app.data.OperationView
import dev.debank.app.feature.payments.operationPaymentId
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.DebankScreenFrame
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.DetailRow
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.MoneyFormat
import kotlin.math.abs

/**
 * Pushed operation detail screen (History tab or Home detail route).
 * Shows the signed, privacy-maskable amount hero and operation metadata;
 * opens a receipt only when the operation maps to a known paymentId.
 */
@Composable
fun OperationDetailScreen(
    operation: OperationView,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val paymentId = remember(operation.id, operation.rawJson) {
        operationPaymentId(operation)
    }
    val cardLabel = remember(operation.cardMasked) {
        operationCardLabel(operation.cardMasked)
    }
    val accountLabel = remember(operation.accountId) {
        operationAccountLabel(operation.accountId)
    }
    val category = operation.categoryName.trim()
    val merchant = operation.merchant.trim()
    val mcc = operation.mcc.trim()
    val operationTime = remember(operation.operationTimeMs) {
        MoneyFormat.formatOperationTime(operation.operationTimeMs)
    }
    val debitingTime = remember(operation.debitingTimeMs) {
        MoneyFormat.formatOperationTime(operation.debitingTimeMs)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            DebankTopBar(
                title = stringResource(R.string.ops_detail_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        DebankScreenFrame(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = Dimens.maxWidthForm,
            scrollable = true,
            verticalPadding = Dimens.spaceMd,
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
        ) {
            AmountText(
                amountMinor = abs(operation.amountMinor),
                currency = operation.currency,
                income = !operation.isDebit,
                emphasized = true,
                maskable = true,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
            )
            Text(
                text = operation.description.ifBlank {
                    stringResource(R.string.ops_no_description)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            DebankCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
                ) {
                    DetailRow(
                        label = stringResource(R.string.ops_detail_status),
                        value = operationStatusLabel(operation.status),
                    )
                    DetailRow(
                        label = stringResource(R.string.ops_detail_type),
                        value = operationTypeLabel(operation.type),
                    )
                    DetailRow(
                        label = stringResource(R.string.ops_detail_category),
                        value = category.ifEmpty { "—" },
                    )
                    if (merchant.isNotEmpty()) {
                        DetailRow(
                            label = stringResource(R.string.ops_detail_merchant),
                            value = merchant,
                        )
                    }
                    if (mcc.isNotEmpty()) {
                        DetailRow(
                            label = stringResource(R.string.ops_detail_mcc),
                            value = mcc,
                        )
                    }
                    DetailRow(
                        label = stringResource(R.string.ops_detail_card),
                        value = cardLabel,
                    )
                    DetailRow(
                        label = stringResource(R.string.ops_detail_operation_time),
                        value = operationTime,
                    )
                    DetailRow(
                        label = stringResource(R.string.ops_detail_debiting_time),
                        value = debitingTime,
                    )
                    DetailRow(
                        label = stringResource(R.string.ops_detail_account),
                        value = accountLabel,
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = Dimens.dividerThickness,
                    )
                    if (paymentId.isNotEmpty()) {
                        DetailRow(
                            label = stringResource(R.string.ops_receipt_label),
                            value = stringResource(R.string.ops_receipt_available),
                        )
                        PrimaryButton(
                            text = stringResource(R.string.ops_open_receipt),
                            onClick = { onOpenReceipt(paymentId) },
                            icon = painterResource(R.drawable.ic_open_external),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.ops_receipt_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
