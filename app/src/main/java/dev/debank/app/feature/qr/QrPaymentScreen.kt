package dev.debank.app.feature.qr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.feature.payments.AmountInputField
import dev.debank.app.feature.payments.PaymentCodeStep
import dev.debank.app.feature.payments.PaymentConfirmStep
import dev.debank.app.feature.payments.PaymentFlowScaffold
import dev.debank.app.feature.payments.PaymentResultView
import dev.debank.app.feature.payments.SourceAccountOptionList
import dev.debank.app.qr.QrScannerPanel
import dev.debank.app.ui.components.InlineLoading
import dev.debank.app.ui.components.OptionRow
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.RadioOptionRow
import dev.debank.app.ui.components.SectionHeader
import dev.debank.app.ui.theme.Dimens
import dev.debank.core.model.Provider

@Composable
fun QrPaymentScreen(
    viewModel: QrPaymentViewModel,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.busy

    val handleBack: () -> Unit = {
        if (!busy) {
            when (state.step) {
                QrPaymentStep.SCAN,
                QrPaymentStep.CODE,
                QrPaymentStep.RESULT -> onBack()

                QrPaymentStep.RESOLVING -> Unit

                QrPaymentStep.CHOOSE_PROVIDER,
                QrPaymentStep.FORM,
                QrPaymentStep.CONFIRM -> viewModel.back()
            }
        }
    }

    BackHandler {
        if (state.submitting) return@BackHandler
        handleBack()
    }

    val title = stringResource(
        when (state.step) {
            QrPaymentStep.SCAN -> R.string.flow_scan_qr
            QrPaymentStep.RESOLVING -> R.string.flow_title_qr_resolving
            QrPaymentStep.CHOOSE_PROVIDER -> R.string.flow_title_choose_recipient
            QrPaymentStep.FORM -> R.string.flow_title_qr_payment
            QrPaymentStep.CONFIRM -> R.string.flow_title_qr_confirm
            QrPaymentStep.CODE -> R.string.flow_title_code
            QrPaymentStep.RESULT -> R.string.flow_title_qr_result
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
            QrPaymentStep.SCAN -> ScanStep(
                state = state,
                onQrText = viewModel::onQrText,
                onRetry = viewModel::consumeError,
            )

            QrPaymentStep.RESOLVING -> ResolvingStep()

            QrPaymentStep.CHOOSE_PROVIDER -> ProviderChoiceStep(
                state = state,
                onSelect = viewModel::selectProvider,
            )

            QrPaymentStep.FORM -> QrFormStep(
                state = state,
                onAmountChange = viewModel::onAmountChange,
                onFieldChange = viewModel::onFieldChange,
                onSelectNds = viewModel::selectNds,
                onSelectAccount = viewModel::selectSourceAccount,
                onCalculate = viewModel::requestQuote,
            )

            QrPaymentStep.CONFIRM -> QrConfirmStep(
                state = state,
                onCancel = viewModel::back,
                onConfirm = { viewModel.confirmPayment() },
            )

            QrPaymentStep.CODE -> QrCodeStep(
                state = state,
                onCodeChange = viewModel::onCodeChange,
                onSubmit = viewModel::submitCode,
                onVerify = viewModel::verifyStatus,
            )

            QrPaymentStep.RESULT -> QrResultStep(
                state = state,
                onOpenReceipt = onOpenReceipt,
                onVerify = viewModel::verifyStatus,
                onNewScan = viewModel::reset,
                onExit = onBack,
            )
        }
    }
}

@Composable
private fun ScanStep(
    state: QrPaymentUiState,
    onQrText: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val scannerActive = state.step == QrPaymentStep.SCAN && state.error == null
    QrScannerPanel(
        active = scannerActive,
        onDecoded = onQrText,
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.error != null) {
        PrimaryButton(
            text = stringResource(R.string.flow_qr_scan_again_action),
            onClick = onRetry,
        )
    }
    Text(
        text = stringResource(R.string.flow_qr_scan_instruction),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = stringResource(R.string.flow_qr_scan_supported),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ResolvingStep() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.space3xl),
        contentAlignment = Alignment.Center,
    ) {
        InlineLoading(text = stringResource(R.string.flow_qr_resolving))
    }
}

@Composable
private fun ProviderChoiceStep(
    state: QrPaymentUiState,
    onSelect: (Provider) -> Unit,
) {
    val enabled = !state.busy
    val fallbackName = stringResource(R.string.flow_recipient_fallback)
    Text(
        text = stringResource(R.string.flow_provider_multiple_explanation),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceXs),
    ) {
        for (provider in state.providers) {
            val title = provider.name.ifBlank {
                provider.id.ifBlank { fallbackName }
            }
            val supporting = provider.id.takeIf {
                provider.name.isNotBlank() && provider.id.isNotBlank()
            }
            OptionRow(
                title = title,
                supporting = supporting,
                enabled = enabled,
                onClick = { onSelect(provider) },
            )
        }
    }
}

@Composable
private fun QrFormStep(
    state: QrPaymentUiState,
    onAmountChange: (String) -> Unit,
    onFieldChange: (String, String) -> Unit,
    onSelectNds: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onCalculate: () -> Unit,
) {
    val provider = state.selectedProvider
    val legal = isLegalProvider(provider)
    val busy = state.busy
    if (provider != null) {
        val providerName = provider.name.ifBlank { provider.id }
        Text(
            text = if (legal) {
                stringResource(R.string.flow_qr_legal_hint)
            } else {
                stringResource(R.string.flow_qr_service_hint, providerName)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AmountInputField(
        value = state.amountInput,
        onValueChange = onAmountChange,
        enabled = !busy,
    )
    for (field in state.fields) {
        val label = field.label + if (field.required) " *" else ""
        val multiline = isQrMultilineField(field, provider)
        OutlinedTextField(
            value = field.value,
            onValueChange = { onFieldChange(field.id, it) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            label = { Text(label) },
            supportingText = if (field.hint.isNotBlank()) {
                { Text(field.hint) }
            } else {
                null
            },
            singleLine = !multiline,
            minLines = if (multiline) 3 else 1,
            maxLines = if (multiline) 6 else 1,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (field.numeric) KeyboardType.Number else KeyboardType.Text,
                imeAction = if (multiline) ImeAction.Default else ImeAction.Next,
            ),
        )
    }
    if (legal) {
        Text(
            text = stringResource(R.string.flow_qr_nds_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
        ) {
            RadioOptionRow(
                selected = state.nds == UNSET_NDS,
                onClick = { onSelectNds(UNSET_NDS) },
                enabled = !busy,
                title = stringResource(R.string.flow_qr_nds_unset),
            )
            RadioOptionRow(
                selected = state.nds == INCLUDED_NDS,
                onClick = { onSelectNds(INCLUDED_NDS) },
                enabled = !busy,
                title = stringResource(R.string.flow_qr_nds_included),
            )
        }
    }
    SectionHeader(title = stringResource(R.string.flow_source_account_title))
    SourceAccountOptionList(
        accounts = state.sourceAccounts,
        selectedId = state.sourceAccountId,
        enabled = !busy,
        onSelect = onSelectAccount,
        emptyMessage = stringResource(R.string.flow_no_source_accounts_qr),
    )
    PrimaryButton(
        text = stringResource(R.string.flow_calculate_commission),
        loading = state.quoting,
        enabled = !busy &&
            state.amountInput.isNotBlank() &&
            state.sourceAccountId.isNotBlank() &&
            state.sourceAccounts.isNotEmpty() &&
            provider != null,
        onClick = onCalculate,
    )
}

@Composable
private fun QrConfirmStep(
    state: QrPaymentUiState,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    PaymentConfirmStep(
        summary = state.summary,
        quoteReady = state.quote != null,
        submitting = state.submitting,
        headline = stringResource(R.string.flow_confirm_payment_headline),
        confirmLabel = stringResource(R.string.flow_confirm_continue),
        providerLabel = stringResource(R.string.flow_summary_payment_method),
        onChange = onCancel,
        onConfirm = onConfirm,
    )
}

@Composable
private fun QrCodeStep(
    state: QrPaymentUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVerify: () -> Unit,
) {
    PaymentCodeStep(
        headline = stringResource(R.string.flow_code_confirm_payment),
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
        providerLabel = stringResource(R.string.flow_summary_payment_method),
        exhaustedMessage = stringResource(R.string.flow_code_exhausted_payment),
    )
}

@Composable
private fun QrResultStep(
    state: QrPaymentUiState,
    onOpenReceipt: (String) -> Unit,
    onVerify: () -> Unit,
    onNewScan: () -> Unit,
    onExit: () -> Unit,
) {
    PaymentResultView(
        attempt = state.currentAttempt,
        summary = state.summary,
        submitting = state.submitting,
        onOpenReceipt = onOpenReceipt,
        onVerify = onVerify,
        newActionLabel = stringResource(R.string.flow_scan_again),
        onNewAction = onNewScan,
        providerLabel = stringResource(R.string.flow_summary_payment_method),
        onExit = onExit,
        exhaustedMessage = stringResource(R.string.flow_code_exhausted_payment),
    )
}
