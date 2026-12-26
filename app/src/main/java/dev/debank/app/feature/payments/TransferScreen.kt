package dev.debank.app.feature.payments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.RadioOptionRow
import dev.debank.app.ui.components.SectionHeader
import dev.debank.app.ui.components.StatusBadge
import dev.debank.app.ui.components.TextAction
import dev.debank.app.ui.theme.Dimens
import dev.debank.core.model.Recipient

@Composable
fun TransferScreen(
    viewModel: TransferViewModel,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.resolving || state.quoting || state.submitting

    val handleBack: () -> Unit = {
        if (!busy) {
            when (state.step) {
                TransferStep.PHONE,
                TransferStep.CODE,
                TransferStep.RESULT -> onBack()

                TransferStep.RECIPIENT,
                TransferStep.AMOUNT,
                TransferStep.CONFIRM -> viewModel.back()
            }
        }
    }

    BackHandler {
        if (state.submitting) return@BackHandler
        handleBack()
    }

    val title = stringResource(
        when (state.step) {
            TransferStep.PHONE -> R.string.flow_title_transfer_phone
            TransferStep.RECIPIENT -> R.string.flow_title_choose_recipient
            TransferStep.AMOUNT -> R.string.flow_title_transfer_amount
            TransferStep.CONFIRM -> R.string.flow_title_transfer_confirm
            TransferStep.CODE -> R.string.flow_title_code
            TransferStep.RESULT -> R.string.flow_title_transfer_result
        },
    )

    PaymentFlowScaffold(
        title = title,
        onBack = handleBack,
        busy = busy,
        step = state.step,
        stepOrdinal = { it.ordinal },
        modifier = modifier,
        error = state.error,
    ) { step ->
        when (step) {
            TransferStep.PHONE -> PhoneStep(
                state = state,
                onPhoneChange = viewModel::onPhoneChange,
                onSubmit = viewModel::submitPhone,
            )

            TransferStep.RECIPIENT -> RecipientStep(
                state = state,
                onSelect = viewModel::selectRecipient,
                onContinue = viewModel::confirmRecipient,
                onChangePhone = viewModel::back,
            )

            TransferStep.AMOUNT -> AmountStep(
                state = state,
                onAmountChange = viewModel::onAmountChange,
                onMessageChange = viewModel::onMessageChange,
                onSelectAccount = viewModel::selectSourceAccount,
                onCalculate = viewModel::requestQuote,
            )

            TransferStep.CONFIRM -> ConfirmStep(
                state = state,
                onCancel = viewModel::back,
                onConfirm = { viewModel.confirmPayment() },
            )

            TransferStep.CODE -> CodeStep(
                state = state,
                onCodeChange = viewModel::onCodeChange,
                onSubmit = viewModel::submitCode,
                onVerify = viewModel::verifyStatus,
            )

            TransferStep.RESULT -> ResultStep(
                state = state,
                onOpenReceipt = onOpenReceipt,
                onVerify = viewModel::verifyStatus,
                onNewTransfer = viewModel::reset,
                onExit = onBack,
            )
        }
    }
}

@Composable
private fun PhoneStep(
    state: TransferUiState,
    onPhoneChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val busy = state.resolving || state.quoting || state.submitting
    Text(
        text = stringResource(R.string.flow_phone_explanation),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = state.phoneInput,
        onValueChange = onPhoneChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        isError = state.error != null,
        label = { Text(stringResource(R.string.flow_phone_label)) },
        placeholder = { Text(stringResource(R.string.flow_phone_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                if (!busy && state.phoneInput.isNotBlank()) onSubmit()
            },
        ),
    )
    PrimaryButton(
        text = stringResource(R.string.flow_next),
        loading = state.resolving,
        enabled = !busy && state.phoneInput.isNotBlank(),
        onClick = onSubmit,
    )
    Text(
        text = stringResource(R.string.flow_phone_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RecipientStep(
    state: TransferUiState,
    onSelect: (Recipient) -> Unit,
    onContinue: () -> Unit,
    onChangePhone: () -> Unit,
) {
    val busy = state.resolving || state.quoting || state.submitting
    val fallbackName = stringResource(R.string.flow_recipient_fallback)
    val defaultBankLabel = stringResource(R.string.flow_default_bank)
    Text(
        text = stringResource(R.string.flow_recipient_multiple_explanation),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
    ) {
        for (recipient in state.recipients) {
            val name = recipient.maskedName.ifBlank { fallbackName }
            val bank = recipientBankName(recipient.bankName, recipient.isTbank)
            val supporting = buildString {
                if (bank.isNotBlank()) append(bank)
                if (recipient.phone.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(recipient.phone)
                }
                if (recipient.isDefaultBank) {
                    if (isNotEmpty()) append(" · ")
                    append(defaultBankLabel)
                }
            }
            RadioOptionRow(
                selected = state.selectedRecipient == recipient,
                onClick = { onSelect(recipient) },
                enabled = !busy,
                title = name,
                supporting = supporting.takeIf { it.isNotBlank() },
                trailing = {
                    StatusBadge(
                        text = recipientProviderLabel(recipient.isTbank),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                },
            )
        }
    }
    PrimaryButton(
        text = stringResource(R.string.flow_continue),
        enabled = !busy && state.selectedRecipient != null,
        onClick = onContinue,
    )
    TextAction(
        text = stringResource(R.string.flow_change_phone),
        onClick = onChangePhone,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AmountStep(
    state: TransferUiState,
    onAmountChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onCalculate: () -> Unit,
) {
    val busy = state.resolving || state.quoting || state.submitting
    val recipient = state.selectedRecipient
    if (recipient != null) {
        val bank = recipientBankName(recipient.bankName, recipient.isTbank)
        val provider = recipientProviderLabel(recipient.isTbank)
        val bankLine = if (bank.equals(provider, ignoreCase = true)) bank else "$bank · $provider"
        RecipientSummaryCard(
            recipientName = recipient.maskedName.ifBlank {
                stringResource(R.string.flow_recipient_fallback)
            },
            phone = state.phoneInput.ifBlank { recipient.phone },
            bankName = bankLine,
        )
    }
    AmountInputField(
        value = state.amountInput,
        onValueChange = onAmountChange,
        enabled = !busy,
    )
    SectionHeader(title = stringResource(R.string.flow_source_account_title))
    SourceAccountOptionList(
        accounts = state.sourceAccounts,
        selectedId = state.sourceAccountId,
        enabled = !busy,
        onSelect = onSelectAccount,
        emptyMessage = stringResource(R.string.flow_no_source_accounts_transfer),
    )
    OutlinedTextField(
        value = state.message,
        onValueChange = onMessageChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        label = { Text(stringResource(R.string.flow_message_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
    PrimaryButton(
        text = stringResource(R.string.flow_calculate_commission),
        loading = state.quoting,
        enabled = !busy &&
            state.amountInput.isNotBlank() &&
            state.sourceAccountId.isNotBlank() &&
            state.sourceAccounts.isNotEmpty() &&
            state.selectedRecipient != null,
        onClick = onCalculate,
    )
}

@Composable
private fun ConfirmStep(
    state: TransferUiState,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    PaymentConfirmStep(
        summary = state.summary,
        quoteReady = state.quote != null,
        submitting = state.submitting,
        headline = stringResource(R.string.flow_confirm_transfer_headline),
        confirmLabel = stringResource(R.string.flow_confirm_continue),
        providerLabel = stringResource(R.string.flow_summary_bank_method),
        onChange = onCancel,
        onConfirm = onConfirm,
    )
}

@Composable
private fun CodeStep(
    state: TransferUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVerify: () -> Unit,
) {
    PaymentCodeStep(
        headline = stringResource(R.string.flow_code_confirm_transfer),
        summary = state.summary,
        codeInput = state.codeInput,
        onCodeChange = onCodeChange,
        codeError = state.codeError,
        attemptsRemaining = state.attemptsRemaining,
        exhausted = state.codeAttemptsExhausted,
        submitting = state.submitting,
        codeLength = state.currentAttempt?.pendingCodeLength?.takeIf { it > 0 } ?: 0,
        onSubmit = onSubmit,
        onVerify = onVerify,
        providerLabel = stringResource(R.string.flow_summary_bank_method),
        exhaustedMessage = stringResource(R.string.flow_code_exhausted_transfer),
    )
}

@Composable
private fun ResultStep(
    state: TransferUiState,
    onOpenReceipt: (String) -> Unit,
    onVerify: () -> Unit,
    onNewTransfer: () -> Unit,
    onExit: () -> Unit,
) {
    PaymentResultView(
        attempt = state.currentAttempt,
        summary = state.summary,
        submitting = state.submitting,
        onOpenReceipt = onOpenReceipt,
        onVerify = onVerify,
        newActionLabel = stringResource(R.string.flow_new_transfer),
        onNewAction = onNewTransfer,
        providerLabel = stringResource(R.string.flow_summary_bank_method),
        onExit = onExit,
        exhaustedMessage = stringResource(R.string.flow_code_exhausted_transfer),
    )
}
