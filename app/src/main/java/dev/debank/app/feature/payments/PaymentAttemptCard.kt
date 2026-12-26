package dev.debank.app.feature.payments

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.R
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptKind
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.StatusBadge
import dev.debank.app.ui.theme.DebankTheme
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.formatOperationTime

/**
 * Shared presentation for a persisted payment attempt: kind, recipient, masked
 * aware amount, semantic status badge, updated time, last error and the resume
 * action for non-terminal attempts. Failed attempts can reuse it read-only via
 * [showResume] = false (no auto-retry action is ever offered).
 */
@Composable
fun PaymentAttemptCard(
    attempt: PaymentAttempt,
    onResume: (PaymentAttempt) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showResume: Boolean = true,
) {
    val kindLabel = stringResource(attemptKindLabelRes(attempt.kind))
    val recipientFallback = stringResource(R.string.pay_recipient_fallback)
    val recipient = attempt.recipientLabel.trim().ifBlank { recipientFallback }
    val currency = attempt.currency.trim().ifBlank { "RUB" }
    val updatedText = remember(attempt.updatedAtMs) {
        formatOperationTime(attempt.updatedAtMs)
    }
    val canResume = showResume && isActiveAttemptStatus(attempt.status)

    DebankCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = if (compact) Dimens.spaceMd else Dimens.cardPadding,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = kindLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Dimens.spaceSm))
            AttemptStatusBadge(attempt.status)
        }
        Spacer(Modifier.height(Dimens.spaceXs))
        Text(
            text = recipient,
            style = if (compact) {
                MaterialTheme.typography.bodyLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Dimens.spaceXs))
        AmountText(
            amountMinor = attempt.totalMinor,
            currency = currency,
            signed = false,
            maskable = true,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Start,
        )
        Spacer(Modifier.height(Dimens.spaceXs))
        Text(
            text = stringResource(R.string.pay_updated, updatedText),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (attempt.status == PaymentAttemptStatus.UNKNOWN) {
            Spacer(Modifier.height(Dimens.spaceXs))
            Text(
                text = stringResource(R.string.pay_unknown_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (attempt.lastError.isNotBlank()) {
            Spacer(Modifier.height(Dimens.spaceSm))
            Text(
                text = attempt.lastError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (canResume) {
            Spacer(Modifier.height(Dimens.spaceMd))
            PrimaryButton(
                text = if (attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION) {
                    stringResource(R.string.pay_continue_confirm)
                } else {
                    stringResource(R.string.pay_check_status)
                },
                onClick = { onResume(attempt) },
            )
        }
    }
}

@Composable
private fun AttemptStatusBadge(status: PaymentAttemptStatus) {
    val colors = DebankTheme.colors
    val containerColor = when (status) {
        PaymentAttemptStatus.COMPLETED -> colors.incomeContainer
        PaymentAttemptStatus.AWAITING_CONFIRMATION,
        PaymentAttemptStatus.EXECUTING,
        -> colors.warningContainer

        PaymentAttemptStatus.UNKNOWN,
        PaymentAttemptStatus.FAILED,
        -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (status) {
        PaymentAttemptStatus.COMPLETED -> colors.onIncomeContainer
        PaymentAttemptStatus.AWAITING_CONFIRMATION,
        PaymentAttemptStatus.EXECUTING,
        -> colors.onWarningContainer

        PaymentAttemptStatus.UNKNOWN,
        PaymentAttemptStatus.FAILED,
        -> MaterialTheme.colorScheme.onErrorContainer
    }
    val icon: Painter? = when (status) {
        PaymentAttemptStatus.UNKNOWN -> painterResource(R.drawable.ic_warning)
        PaymentAttemptStatus.FAILED -> painterResource(R.drawable.ic_error)
        else -> null
    }
    StatusBadge(
        text = stringResource(attemptStatusLabelRes(status)),
        containerColor = containerColor,
        contentColor = contentColor,
        icon = icon,
    )
}

@StringRes
private fun attemptKindLabelRes(kind: PaymentAttemptKind): Int = when (kind) {
    PaymentAttemptKind.QR -> R.string.pay_kind_qr
    PaymentAttemptKind.TRANSFER -> R.string.pay_kind_transfer
}

@StringRes
private fun attemptStatusLabelRes(status: PaymentAttemptStatus): Int = when (status) {
    PaymentAttemptStatus.EXECUTING -> R.string.pay_status_executing
    PaymentAttemptStatus.AWAITING_CONFIRMATION -> R.string.pay_status_awaiting
    PaymentAttemptStatus.COMPLETED -> R.string.pay_status_completed
    PaymentAttemptStatus.FAILED -> R.string.pay_status_failed
    PaymentAttemptStatus.UNKNOWN -> R.string.pay_status_unknown
}
