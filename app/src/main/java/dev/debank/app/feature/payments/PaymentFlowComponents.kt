package dev.debank.app.feature.payments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.debank.app.R
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.NoticeBanner
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.RadioOptionRow
import dev.debank.app.ui.components.SecondaryButton
import dev.debank.app.ui.components.StatusBadge
import dev.debank.app.ui.components.SummaryCard
import dev.debank.app.ui.components.SummaryRow
import dev.debank.app.ui.components.TextAction
import dev.debank.app.ui.theme.DebankTheme
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.LocalReduceMotion
import dev.debank.app.ui.theme.Motion

/**
 * Shared payment-flow scaffold for Transfer and QR flows.
 *
 * - `DebankTopBar` with per-step title, back button and busy spinner.
 * - Fresh scroll position reset to the top on each step change.
 * - `consumeWindowInsets` + `imePadding` around a vertical scroll frame max 560 dp.
 * - `AnimatedContent` keyed by [step] ordinal: forward slides right-to-left,
 *   backward reverses, 220 ms; skipped entirely when [LocalReduceMotion] is set.
 */
@Composable
fun <S> PaymentFlowScaffold(
    title: String,
    onBack: () -> Unit,
    busy: Boolean,
    step: S,
    stepOrdinal: (S) -> Int,
    modifier: Modifier = Modifier,
    error: String? = null,
    content: @Composable ColumnScope.(S) -> Unit,
) {
    val ordinal = stepOrdinal(step)
    val loadingLabel = stringResource(R.string.flow_loading_default)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DebankTopBar(
                title = title,
                onBack = onBack,
                actions = {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = Dimens.spaceLg)
                                .size(Dimens.iconSizeSmall)
                                .semantics { contentDescription = loadingLabel },
                            strokeWidth = 2.dp,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            // New ScrollState per step resets the scroll position to the top.
            val scrollState = remember(ordinal) { ScrollState(0) }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = Dimens.maxWidthForm)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(
                        horizontal = Dimens.screenPaddingCompact,
                        vertical = Dimens.spaceLg,
                    ),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
            ) {
                if (!error.isNullOrBlank()) {
                    ErrorBanner(message = error)
                }
                val reduceMotion = LocalReduceMotion.current
                if (reduceMotion) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
                    ) {
                        content(step)
                    }
                } else {
                    val offsetPx = with(LocalDensity.current) {
                        MOTION_SLIDE_DP.dp.roundToPx()
                    }
                    AnimatedContent(
                        targetState = step,
                        transitionSpec = {
                            val forward = stepOrdinal(targetState) > stepOrdinal(initialState)
                            val direction = if (forward) 1 else -1
                            val enter = slideInHorizontally(
                                animationSpec = tween(
                                    durationMillis = Motion.Medium,
                                    easing = Motion.enterEasing,
                                ),
                            ) { width ->
                                direction * minOf(offsetPx, width)
                            } + fadeIn(
                                animationSpec = tween(
                                    durationMillis = Motion.Medium,
                                    easing = Motion.enterEasing,
                                ),
                            )
                            val exit = slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = Motion.Medium,
                                    easing = Motion.exitEasing,
                                ),
                            ) { width ->
                                -direction * minOf(offsetPx, width)
                            } + fadeOut(
                                animationSpec = tween(
                                    durationMillis = Motion.Medium,
                                    easing = Motion.exitEasing,
                                ),
                            )
                            enter togetherWith exit
                        },
                        label = "payment-step",
                    ) { targetStep ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
                        ) {
                            content(targetStep)
                        }
                    }
                }
            }
        }
    }
}

private const val MOTION_SLIDE_DP = 24

/**
 * Exact payment summary card used on confirm/code/result screens.
 * All amounts are plain formatted text, never masked.
 */
@Composable
fun PaymentSummaryCard(
    summary: TransferSummary,
    modifier: Modifier = Modifier,
    providerLabel: String = stringResource(R.string.flow_summary_bank_method),
    note: String? = null,
) {
    val currency = summary.currency
    SummaryCard(
        modifier = modifier,
        totalLabel = stringResource(R.string.flow_summary_total),
        totalValue = formatMinor(summary.totalMinor, currency),
        note = note,
    ) {
        SummaryRow(
            label = stringResource(R.string.flow_summary_recipient),
            value = summary.recipientLabel.ifBlank { "—" },
        )
        if (summary.recipientPhone.isNotBlank()) {
            SummaryRow(
                label = stringResource(R.string.flow_summary_phone),
                value = summary.recipientPhone,
            )
        }
        SummaryRow(
            label = providerLabel,
            value = summary.provider.ifBlank { "—" },
        )
        SummaryRow(
            label = stringResource(R.string.flow_summary_source_account),
            value = summary.sourceAccountName.ifBlank { "—" },
        )
        SummaryRow(
            label = stringResource(R.string.flow_summary_amount),
            value = formatMinor(summary.amountMinor, currency),
        )
        SummaryRow(
            label = stringResource(R.string.flow_summary_commission),
            value = formatMinor(summary.commissionMinor, currency),
        )
    }
}

/** Recipient summary shown at the top of the phone-transfer amount step. */
@Composable
fun RecipientSummaryCard(
    recipientName: String,
    phone: String,
    bankName: String,
    modifier: Modifier = Modifier,
) {
    DebankCard(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.flow_summary_recipient),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Dimens.space2xs))
        Text(
            text = recipientName.ifBlank { stringResource(R.string.flow_recipient_fallback) },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (phone.isNotBlank()) {
            Spacer(Modifier.height(Dimens.space2xs))
            Text(
                text = phone,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (bankName.isNotBlank()) {
            Spacer(Modifier.height(Dimens.space2xs))
            Text(
                text = bankName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Single-select list of ruble source accounts; each row is one focus stop. */
@Composable
fun SourceAccountOptionList(
    accounts: List<SourceAccountOption>,
    selectedId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    emptyMessage: String = stringResource(R.string.flow_no_source_accounts_transfer),
) {
    if (accounts.isEmpty()) {
        ErrorBanner(message = emptyMessage)
        return
    }
    val accountFallback = stringResource(R.string.flow_account_fallback)
    val creditSuffix = stringResource(R.string.flow_account_credit_suffix)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
    ) {
        for (option in accounts) {
            val balance = stringResource(R.string.flow_account_balance, formatMinor(option.balanceMinor)) +
                if (option.isCredit) creditSuffix else ""
            RadioOptionRow(
                selected = option.id == selectedId,
                onClick = { onSelect(option.id) },
                enabled = enabled,
                title = option.name.ifBlank { accountFallback },
                supporting = balance,
            )
        }
    }
}

/**
 * Shared CONFIRM step: explicit recipient, amount, commission and total summary,
 * no-auto-retry note, primary confirm disabled while submitting, and a single
 * secondary "Изменить"/"Назад" action. Never applies privacy masking.
 */
@Composable
fun PaymentConfirmStep(
    summary: TransferSummary?,
    quoteReady: Boolean,
    submitting: Boolean,
    headline: String,
    confirmLabel: String,
    providerLabel: String,
    onChange: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!quoteReady || summary == null) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
        ) {
            ErrorBanner(message = stringResource(R.string.flow_quote_unavailable))
            SecondaryButton(
                text = stringResource(R.string.flow_back),
                onClick = onChange,
                enabled = !submitting,
            )
        }
        return
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        PaymentSummaryCard(
            summary = summary,
            providerLabel = providerLabel,
            note = stringResource(R.string.flow_no_auto_retry_note),
        )
        PrimaryButton(
            text = confirmLabel,
            onClick = onConfirm,
            loading = submitting,
            enabled = !submitting,
        )
        SecondaryButton(
            text = stringResource(R.string.flow_change),
            onClick = onChange,
            enabled = !submitting,
        )
    }
}

/**
 * Shared CODE step: masked InputType NumberPassword, attempts remaining,
 * inline ErrorBanner, and an exhausted-attempts branch that switches to
 * "Проверить статус" instead of allowing more code entries.
 */
@Composable
fun PaymentCodeStep(
    headline: String,
    summary: TransferSummary?,
    codeInput: String,
    onCodeChange: (String) -> Unit,
    codeError: String?,
    attemptsRemaining: Int,
    exhausted: Boolean,
    submitting: Boolean,
    codeLength: Int,
    onSubmit: () -> Unit,
    onVerify: () -> Unit,
    providerLabel: String,
    exhaustedMessage: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (summary != null) {
            PaymentSummaryCard(
                summary = summary,
                providerLabel = providerLabel,
            )
        }
        val hint = if (codeLength > 0) {
            stringResource(R.string.flow_code_hint_length, codeLength)
        } else {
            stringResource(R.string.flow_code_hint)
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                R.string.flow_code_attempts_remaining,
                attemptsRemaining,
                PaymentJournal.MAX_CONFIRM_ATTEMPTS,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (exhausted) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (exhausted) {
            NoticeBanner(message = exhaustedMessage, isWarning = true)
            if (!codeError.isNullOrBlank() && codeError != exhaustedMessage) {
                ErrorBanner(message = codeError)
            }
            PrimaryButton(
                text = stringResource(R.string.flow_verify_status),
                onClick = onVerify,
                loading = submitting,
                enabled = !submitting,
            )
        } else {
            OutlinedTextField(
                value = codeInput,
                onValueChange = onCodeChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = !submitting,
                label = { Text(stringResource(R.string.flow_code_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (!submitting && codeInput.isNotBlank()) onSubmit()
                    },
                ),
            )
            if (!codeError.isNullOrBlank()) {
                ErrorBanner(message = codeError)
            }
            PrimaryButton(
                text = stringResource(R.string.flow_code_submit),
                onClick = onSubmit,
                loading = submitting,
                enabled = !submitting && codeInput.isNotBlank(),
            )
        }
    }
}

/**
 * Shared RESULT step: semantic status badge, description, strong warning for
 * UNKNOWN/EXECUTING, payment id, error, exact payment summary, receipt/new-flow
 * actions and an exit-to-main action. No privacy masking on any amount.
 */
@Composable
fun PaymentResultView(
    attempt: PaymentAttempt?,
    summary: TransferSummary?,
    submitting: Boolean,
    onOpenReceipt: (String) -> Unit,
    onVerify: () -> Unit,
    newActionLabel: String,
    onNewAction: () -> Unit,
    providerLabel: String,
    modifier: Modifier = Modifier,
    onExit: (() -> Unit)? = null,
    exhaustedMessage: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        if (attempt == null) {
            DebankCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.flow_no_operation_data),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PrimaryButton(
                text = newActionLabel,
                onClick = onNewAction,
                enabled = !submitting,
            )
            if (onExit != null) {
                TextAction(
                    text = stringResource(R.string.flow_home),
                    onClick = onExit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            return
        }

        val status = attempt.status
        val extended = DebankTheme.colors
        val badgeContainer = when (status) {
            PaymentAttemptStatus.COMPLETED -> extended.incomeContainer
            PaymentAttemptStatus.AWAITING_CONFIRMATION,
            PaymentAttemptStatus.EXECUTING -> extended.warningContainer
            PaymentAttemptStatus.UNKNOWN,
            PaymentAttemptStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        }
        val badgeContent = when (status) {
            PaymentAttemptStatus.COMPLETED -> extended.onIncomeContainer
            PaymentAttemptStatus.AWAITING_CONFIRMATION,
            PaymentAttemptStatus.EXECUTING -> extended.onWarningContainer
            PaymentAttemptStatus.UNKNOWN,
            PaymentAttemptStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        }
        val badgeIcon = when (status) {
            PaymentAttemptStatus.COMPLETED -> R.drawable.ic_check
            PaymentAttemptStatus.AWAITING_CONFIRMATION,
            PaymentAttemptStatus.EXECUTING -> R.drawable.ic_info
            PaymentAttemptStatus.UNKNOWN -> R.drawable.ic_warning
            PaymentAttemptStatus.FAILED -> R.drawable.ic_error
        }
        val paymentId = attempt.paymentId.orEmpty().trim()
        val lastError = attempt.lastError.orEmpty().trim()
        val pending = status == PaymentAttemptStatus.UNKNOWN ||
            status == PaymentAttemptStatus.EXECUTING

        DebankCard(modifier = Modifier.fillMaxWidth()) {
            StatusBadge(
                text = attemptStatusLabel(status),
                containerColor = badgeContainer,
                contentColor = badgeContent,
                icon = painterResource(badgeIcon),
            )
            Spacer(Modifier.height(Dimens.spaceSm))
            Text(
                text = attemptStatusDescription(status),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (pending) {
                Spacer(Modifier.height(Dimens.spaceMd))
                ErrorBanner(message = stringResource(R.string.flow_unknown_warning))
            }
            if (status == PaymentAttemptStatus.AWAITING_CONFIRMATION &&
                attempt.confirmAttemptsUsed >= PaymentJournal.MAX_CONFIRM_ATTEMPTS
            ) {
                Spacer(Modifier.height(Dimens.spaceMd))
                NoticeBanner(
                    message = exhaustedMessage
                        ?: stringResource(R.string.flow_code_exhausted_payment),
                    isWarning = true,
                )
            }
            if (paymentId.isNotEmpty()) {
                Spacer(Modifier.height(Dimens.spaceMd))
                Text(
                    text = stringResource(R.string.flow_summary_payment_id),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimens.space2xs))
                Text(
                    text = paymentId,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (lastError.isNotEmpty()) {
                Spacer(Modifier.height(Dimens.spaceMd))
                ErrorBanner(message = lastError)
            }
        }

        if (summary != null) {
            PaymentSummaryCard(
                summary = summary,
                providerLabel = providerLabel,
            )
        }

        if (status == PaymentAttemptStatus.COMPLETED && paymentId.isNotEmpty()) {
            PrimaryButton(
                text = stringResource(R.string.flow_receipt),
                onClick = { onOpenReceipt(paymentId) },
                enabled = !submitting,
            )
        }
        if (status == PaymentAttemptStatus.UNKNOWN ||
            status == PaymentAttemptStatus.EXECUTING ||
            status == PaymentAttemptStatus.AWAITING_CONFIRMATION
        ) {
            PrimaryButton(
                text = stringResource(R.string.flow_verify_status),
                onClick = onVerify,
                loading = submitting,
                enabled = !submitting,
            )
        }
        if (status == PaymentAttemptStatus.COMPLETED || status == PaymentAttemptStatus.FAILED) {
            SecondaryButton(
                text = newActionLabel,
                onClick = onNewAction,
                enabled = !submitting,
            )
        }
        if (onExit != null) {
            TextAction(
                text = stringResource(R.string.flow_home),
                onClick = onExit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Simple amount text field with decimal keyboard and ruble suffix.
 */
@Composable
fun AmountInputField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = isError,
        label = { Text(stringResource(R.string.flow_amount_label)) },
        placeholder = { Text(stringResource(R.string.flow_amount_placeholder)) },
        suffix = { Text(stringResource(R.string.flow_amount_suffix)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
    )
}
