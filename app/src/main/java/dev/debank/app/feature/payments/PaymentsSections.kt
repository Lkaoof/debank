package dev.debank.app.feature.payments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.debank.app.R
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.ui.components.InlineLoading
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.SecondaryButton
import dev.debank.app.ui.components.SectionHeader
import dev.debank.app.ui.theme.Dimens

/** Payments entry actions: always visible, never affected by Home customization. */
@Composable
internal fun PaymentsActionsSection(
    onNewTransfer: () -> Unit,
    onNewQr: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
    ) {
        PrimaryButton(
            text = stringResource(R.string.pay_transfer_action),
            onClick = onNewTransfer,
            icon = painterResource(R.drawable.ic_transfer),
        )
        SecondaryButton(
            text = stringResource(R.string.pay_qr_action),
            onClick = onNewQr,
            icon = painterResource(R.drawable.ic_qr),
        )
    }
}

/**
 * Section header with optional action and an inline spinner under the title while
 * [loading] is true (never replaces existing list content).
 */
@Composable
internal fun PaymentsSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionEnabled: Boolean = true,
    loading: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = title,
            actionLabel = actionLabel,
            onAction = onAction,
            actionEnabled = actionEnabled,
        )
        if (loading) {
            InlineLoading(
                modifier = Modifier.padding(
                    start = Dimens.spaceSm,
                    top = Dimens.spaceXs,
                    bottom = Dimens.spaceXs,
                ),
            )
        }
    }
}

/** Non-terminal attempts: pinned above transfers; never hideable. */
internal fun LazyListScope.activeAttemptsSection(
    attempts: List<PaymentAttempt>,
    onResume: (PaymentAttempt) -> Unit,
) {
    if (attempts.isEmpty()) return
    item(key = "payments-active-header", contentType = "section-header") {
        PaymentsSectionHeader(title = stringResource(R.string.pay_active_title))
    }
    items(
        items = attempts,
        key = { attempt -> "payments-active-${attempt.key}" },
        contentType = { "active-attempt" },
    ) { attempt ->
        PaymentAttemptCard(
            attempt = attempt,
            onResume = onResume,
        )
    }
}

/**
 * Failed attempts kept visible read-only (no retry action, journal untouched).
 * [collapsed] is transient per-screen state; collapsing never deletes records.
 */
internal fun LazyListScope.failedAttemptsSection(
    attempts: List<PaymentAttempt>,
    collapsed: Boolean,
    onToggleCollapsed: () -> Unit,
) {
    if (attempts.isEmpty()) return
    item(key = "payments-failed-header", contentType = "section-header") {
        PaymentsSectionHeader(
            title = stringResource(R.string.pay_failed_title),
            actionLabel = stringResource(
                if (collapsed) R.string.pay_failed_show else R.string.pay_failed_hide,
            ),
            onAction = onToggleCollapsed,
        )
    }
    if (!collapsed) {
        items(
            items = attempts,
            key = { attempt -> "payments-failed-${attempt.key}" },
            contentType = { "failed-attempt" },
        ) { attempt ->
            PaymentAttemptCard(
                attempt = attempt,
                onResume = {},
                showResume = false,
            )
        }
    }
}

/** Small caption used above grouped document/statement rows. */
@Composable
internal fun PaymentsGroupCaption(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = Dimens.spaceXs),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
